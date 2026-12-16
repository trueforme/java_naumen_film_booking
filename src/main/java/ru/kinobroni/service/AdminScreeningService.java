package ru.kinobroni.service;

import org.postgresql.util.PSQLException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.SeatRepository;
import ru.kinobroni.repository.UserRepository;
import ru.kinobroni.service.dto.ScreeningStatusView;
import ru.kinobroni.service.dto.ScreeningView;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** Управляет расписанием сеансов, проверяя зал, фильм и временные конфликты. */
@Service
@Transactional(readOnly = true)
public class AdminScreeningService {

    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");
    private static final Instant MIN_DATE = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DATE = Instant.parse("+10000-01-01T00:00:00Z");
    private static final int MAX_PAGE_SIZE = 100;

    private final ScreeningRepository screenings;
    private final ScreeningSeatRepository screeningSeats;
    private final MovieRepository movies;
    private final HallRepository halls;
    private final SeatRepository seats;
    private final BookingRepository bookings;
    private final UserRepository users;
    private final AuditEventRepository auditEvents;
    private final Clock clock;

    public AdminScreeningService(
            ScreeningRepository screenings,
            ScreeningSeatRepository screeningSeats,
            MovieRepository movies,
            HallRepository halls,
            SeatRepository seats,
            BookingRepository bookings,
            UserRepository users,
            AuditEventRepository auditEvents,
            Clock clock) {
        this.screenings = screenings;
        this.screeningSeats = screeningSeats;
        this.movies = movies;
        this.halls = halls;
        this.seats = seats;
        this.bookings = bookings;
        this.users = users;
        this.auditEvents = auditEvents;
        this.clock = clock;
    }

    public Page<ScreeningView> list(int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InputValidationException(
                    "Размер страницы должен быть от 1 до " + MAX_PAGE_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
        return screenings
                .findAllForAdmin(PageRequest.of(page, size, Sort.by("startsAt", "id")))
                .map(AdminScreeningService::toView);
    }

    public ScreeningView get(long id) {
        return screenings
                .findForAdminById(id)
                .map(AdminScreeningService::toView)
                .orElseThrow(() -> new ScreeningNotFoundException(id));
    }

    public CreationOptions creationOptions() {
        return new CreationOptions(
                movies.findAll(Sort.by("title", "id")).stream()
                        .map(movie -> new Option(movie.getId(), movie.getTitle()))
                        .toList(),
                availableHalls());
    }

    public List<Option> availableHalls() {
        return halls.findByArchivedFalseOrderByNameAscIdAsc().stream()
                .map(hall -> new Option(hall.getId(), hall.getName()))
                .toList();
    }

    public String editBlockReason(ScreeningView screening) {
        ScreeningStatus status =
                switch (screening.status()) {
                    case SCHEDULED -> ScreeningStatus.SCHEDULED;
                    case CANCELLED -> ScreeningStatus.CANCELLED;
                };
        return editBlockReason(screening.id(), status, screening.startsAt());
    }

    private String editBlockReason(long id, ScreeningStatus status, Instant startsAt) {
        if (status != ScreeningStatus.SCHEDULED) {
            return "Отменённый сеанс нельзя редактировать";
        }
        if (!startsAt.isAfter(clock.instant())) {
            return "Начавшийся сеанс нельзя редактировать";
        }
        if (bookings.existsByScreeningId(id)) {
            return "Сеанс с историей бронирований нельзя редактировать";
        }
        return null;
    }

    @Transactional
    public ScreeningView create(Long movieId, Long hallId, Instant startsAt, BigDecimal price) {
        try {
            return createSchedule(movieId, hallId, startsAt, price);
        } catch (RuntimeException error) {
            throw scheduleWriteError(error);
        }
    }

    private ScreeningView createSchedule(
            Long movieId, Long hallId, Instant startsAt, BigDecimal price) {
        if (movieId == null || movieId <= 0) {
            throw new InputValidationException("movieId", "Выберите фильм");
        }
        validateSchedule(hallId, startsAt, price);
        Hall hall =
                halls.findByIdForUpdate(hallId)
                        .orElseThrow(() -> new HallNotFoundException(hallId));
        Movie movie =
                movies.findById(movieId)
                        .orElseThrow(
                                () ->
                                        new InputValidationException(
                                                "movieId", "Выбранный фильм не найден"));
        if (hall.isArchived()) {
            throw new ScreeningConflictException("В архивном зале нельзя создать сеанс");
        }
        List<Seat> hallSeats = requireHallSeats(hallId);
        Instant endsAt = startsAt.plus(movie.getDurationMinutes(), ChronoUnit.MINUTES);
        validateEnd(endsAt);
        validateFutureStart(startsAt, clock.instant());

        Screening screening = new Screening();
        screening.setHall(hall);
        screening.setMovie(movie);
        screening.setStartsAt(startsAt);
        screening.setEndsAt(endsAt);
        screening.setPrice(price.setScale(2));
        screening.setStatus(ScreeningStatus.SCHEDULED);
        screenings.saveAndFlush(screening);
        createScreeningSeats(screening, hallSeats);
        return toView(screening);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScreeningView update(
            long id,
            Long hallId,
            Instant startsAt,
            BigDecimal price,
            Long expectedVersion,
            String actorLogin) {
        try {
            return updateSchedule(id, hallId, startsAt, price, expectedVersion, actorLogin);
        } catch (RuntimeException error) {
            throw scheduleWriteError(error);
        }
    }

    private ScreeningView updateSchedule(
            long id,
            Long hallId,
            Instant startsAt,
            BigDecimal price,
            Long expectedVersion,
            String actorLogin) {
        Screening screening =
                screenings
                        .findByIdForUpdate(id)
                        .orElseThrow(() -> new ScreeningNotFoundException(id));
        validateSchedule(hallId, startsAt, price);
        Instant oldStart = screening.getStartsAt();
        String reason = editBlockReason(id, screening.getStatus(), oldStart);
        if (reason != null) {
            throw new ScreeningConflictException(reason);
        }

        if (expectedVersion == null || expectedVersion < 0) {
            throw new InputValidationException(
                    "expectedVersion", "Обновите форму перед сохранением");
        }
        if (expectedVersion != screening.getVersion()) {
            throw new ScreeningConflictException(
                    "Данные сеанса изменились. Обновите форму перед сохранением");
        }

        long sourceHallId = screening.getHall().getId();
        boolean movingHall = sourceHallId != hallId;
        boolean movingTime = !startsAt.equals(oldStart);
        Hall hall = screening.getHall();
        List<Seat> hallSeats = List.of();
        if (movingHall) {
            // Сначала сеанс; залы блокируются по ID, в том числе при встречных переносах.
            if (sourceHallId < hallId) {
                lockHallForEdit(sourceHallId);
                hall = lockHallForEdit(hallId);
            } else {
                hall = lockHallForEdit(hallId);
                lockHallForEdit(sourceHallId);
            }
            if (hall.isArchived()) {
                throw new ScreeningConflictException("Нельзя перенести сеанс в архивный зал");
            }
            hallSeats = requireHallSeats(hallId);
        } else if (movingTime) {
            hall = lockHallForEdit(hallId);
        }
        Instant endsAt = screening.getEndsAt();
        if (movingTime) {
            endsAt = startsAt.plus(Duration.between(oldStart, endsAt));
        }
        validateEnd(endsAt);

        if (movingHall) {
            // Составной FK требует удалить старые места до изменения зала сеанса.
            screeningSeats.deleteForScreening(id);
            screeningSeats.flush();
        }
        validateEditTimes(oldStart, startsAt);
        if (!movingHall && !movingTime && price.compareTo(screening.getPrice()) == 0) {
            return toView(screening);
        }
        screening.setHall(hall);
        screening.setStartsAt(startsAt);
        screening.setEndsAt(endsAt);
        screening.setPrice(price.setScale(2));
        screenings.saveAndFlush(screening);
        if (movingHall) {
            createScreeningSeats(screening, hallSeats);
            screeningSeats.flush();
        }
        Instant updatedAt = validateEditTimes(oldStart, startsAt);
        recordUpdate(id, actorLogin, updatedAt);
        return toView(screening);
    }

    private void recordUpdate(long screeningId, String actorLogin, Instant updatedAt) {
        var actor =
                users.findByLogin(actorLogin)
                        .filter(user -> user.getRole() == Role.ADMIN)
                        .orElseThrow(
                                () ->
                                        new AccessDeniedException(
                                                "Недостаточно прав для редактирования сеанса"));
        AuditEvent event = new AuditEvent();
        event.setActor(actor);
        event.setAction("SCREENING_UPDATED");
        event.setEntityType("SCREENING");
        event.setEntityId(screeningId);
        event.setCreatedAt(updatedAt);
        event.setDetails(Map.of());
        auditEvents.save(event);
    }

    private static void validateSchedule(Long hallId, Instant startsAt, BigDecimal price) {
        if (hallId == null || hallId <= 0) {
            throw new InputValidationException("hallId", "Выберите зал");
        }
        if (startsAt == null
                || startsAt.isBefore(MIN_DATE)
                || !startsAt.isBefore(MAX_DATE)
                || startsAt.getNano() % 1_000 != 0) {
            throw new InputValidationException(
                    "startsAt", "Укажите корректное время начала (точность до микросекунд)");
        }
        if (price == null
                || price.signum() < 0
                || price.compareTo(MAX_PRICE) > 0
                || price.stripTrailingZeros().scale() > 2) {
            throw new InputValidationException(
                    "price", "Цена должна быть от 0 до 9999999999.99 с точностью до копейки");
        }
    }

    private List<Seat> requireHallSeats(long hallId) {
        List<Seat> hallSeats = seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId);
        if (hallSeats.isEmpty()) {
            throw new ScreeningConflictException("В зале нет мест");
        }
        return hallSeats;
    }

    private static void validateEnd(Instant endsAt) {
        if (!endsAt.isBefore(MAX_DATE)) {
            throw new InputValidationException(
                    "startsAt", "Время окончания выходит за допустимые пределы");
        }
    }

    private static void validateFutureStart(Instant startsAt, Instant now) {
        if (!startsAt.isAfter(now)) {
            throw new InputValidationException("startsAt", "Начало сеанса должно быть в будущем");
        }
    }

    private Hall lockHallForEdit(long hallId) {
        return halls.findByIdForUpdate(hallId)
                .orElseThrow(
                        () -> new InputValidationException("hallId", "Выбранный зал не найден"));
    }

    private Instant validateEditTimes(Instant oldStart, Instant newStart) {
        Instant now = clock.instant();
        if (!oldStart.isAfter(now)) {
            throw new ScreeningConflictException("Начавшийся сеанс нельзя редактировать");
        }
        validateFutureStart(newStart, now);
        return now;
    }

    private static RuntimeException scheduleWriteError(RuntimeException error) {
        if (error instanceof OptimisticLockingFailureException) {
            return new ScreeningConflictException(
                    "Данные сеанса изменились. Обновите форму перед сохранением");
        }
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof PSQLException violation
                    && "23P01".equals(violation.getSQLState())
                    && violation.getServerErrorMessage() != null
                    && "ex_screenings_overlap"
                            .equals(violation.getServerErrorMessage().getConstraint())) {
                return new ScreeningConflictException("В это время в зале уже запланирован сеанс");
            }
            if (cause instanceof SQLException sql
                    && sql.getSQLState() != null
                    && switch (sql.getSQLState()) {
                        case "40001", "40P01", "55P03" -> true;
                        default -> false;
                    }) {
                return new ScreeningConflictException(
                        "Расписание одновременно изменилось. Обновите данные и повторите операцию");
            }
        }
        return error;
    }

    private void createScreeningSeats(Screening screening, List<Seat> hallSeats) {
        screeningSeats.saveAll(
                hallSeats.stream()
                        .map(
                                seat -> {
                                    ScreeningSeat screeningSeat = new ScreeningSeat();
                                    screeningSeat.setHall(screening.getHall());
                                    screeningSeat.setScreening(screening);
                                    screeningSeat.setSeat(seat);
                                    return screeningSeat;
                                })
                        .toList());
    }

    private static ScreeningView toView(Screening screening) {
        return new ScreeningView(
                screening.getId(),
                screening.getMovie().getId(),
                screening.getMovie().getTitle(),
                screening.getHall().getId(),
                screening.getHall().getName(),
                screening.getStartsAt(),
                screening.getEndsAt(),
                screening.getPrice(),
                switch (screening.getStatus()) {
                    case SCHEDULED -> ScreeningStatusView.SCHEDULED;
                    case CANCELLED -> ScreeningStatusView.CANCELLED;
                },
                screening.getVersion());
    }

    /**
     * Идентификатор и подпись элемента выпадающего списка.
     *
     * @param id идентификатор
     * @param label отображаемая подпись
     */
    public record Option(long id, String label) {}

    /**
     * Доступные фильмы и залы для формы создания сеанса.
     *
     * @param movies доступные фильмы
     * @param halls доступные залы
     */
    public record CreationOptions(List<Option> movies, List<Option> halls) {}
}
