package ru.kinobroni.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.SeatRepository;
import ru.kinobroni.service.dto.ScreeningStatusView;
import ru.kinobroni.service.dto.ScreeningView;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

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
    private final Clock clock;

    public AdminScreeningService(
            ScreeningRepository screenings,
            ScreeningSeatRepository screeningSeats,
            MovieRepository movies,
            HallRepository halls,
            SeatRepository seats,
            Clock clock) {
        this.screenings = screenings;
        this.screeningSeats = screeningSeats;
        this.movies = movies;
        this.halls = halls;
        this.seats = seats;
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
                halls.findByArchivedFalseOrderByNameAscIdAsc().stream()
                        .map(hall -> new Option(hall.getId(), hall.getName()))
                        .toList());
    }

    @Transactional
    public ScreeningView create(Long movieId, Long hallId, Instant startsAt, BigDecimal price) {
        if (movieId == null || movieId <= 0) {
            throw new InputValidationException("movieId", "Выберите фильм");
        }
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
        List<Seat> hallSeats = seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId);
        if (hallSeats.isEmpty()) {
            throw new ScreeningConflictException("В зале нет мест");
        }
        Instant endsAt = startsAt.plus(movie.getDurationMinutes(), ChronoUnit.MINUTES);
        if (!endsAt.isBefore(MAX_DATE)) {
            throw new InputValidationException(
                    "startsAt", "Время окончания выходит за допустимые пределы");
        }

        if (!startsAt.isAfter(clock.instant())) {
            throw new InputValidationException("startsAt", "Начало сеанса должно быть в будущем");
        }

        Screening screening = new Screening();
        screening.setHall(hall);
        screening.setMovie(movie);
        screening.setStartsAt(startsAt);
        screening.setEndsAt(endsAt);
        screening.setPrice(price.setScale(2));
        screening.setStatus(ScreeningStatus.SCHEDULED);
        try {
            screenings.saveAndFlush(screening);
        } catch (DataIntegrityViolationException error) {
            if (error.getMostSpecificCause() instanceof SQLException violation
                    && "23P01".equals(violation.getSQLState())) {
                throw new ScreeningConflictException("В это время в зале уже запланирован сеанс");
            }
            throw error;
        }
        screeningSeats.saveAll(
                hallSeats.stream()
                        .map(
                                seat -> {
                                    ScreeningSeat screeningSeat = new ScreeningSeat();
                                    screeningSeat.setHall(hall);
                                    screeningSeat.setScreening(screening);
                                    screeningSeat.setSeat(seat);
                                    return screeningSeat;
                                })
                        .toList());
        return toView(screening);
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
                });
    }

    public record Option(long id, String label) {}

    public record CreationOptions(List<Option> movies, List<Option> halls) {}
}
