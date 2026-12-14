package ru.kinobroni.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.UserRepository;
import ru.kinobroni.service.dto.ScreeningLayout.State;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class BookingService {

    private final BookingRepository bookings;
    private final BookingItemRepository items;
    private final ScreeningRepository screenings;
    private final ScreeningSeatRepository seats;
    private final UserRepository users;
    private final Clock clock;

    public BookingService(
            BookingRepository bookings,
            BookingItemRepository items,
            ScreeningRepository screenings,
            ScreeningSeatRepository seats,
            UserRepository users,
            Clock clock) {
        this.bookings = bookings;
        this.items = items;
        this.screenings = screenings;
        this.seats = seats;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long create(String login, long screeningId, List<Long> placeIds, UUID operationId) {
        Set<Long> selected = validate(placeIds, operationId);
        Screening screening = lockScreening(screeningId);
        long userId =
                users.findByLogin(login)
                        .orElseThrow(() -> new AccessDeniedException("Требуется вход"))
                        .getId();
        var previous = bookings.findByUserIdAndOperationId(userId, operationId);
        if (previous.isPresent()) {
            return replay(previous.get(), screeningId, selected);
        }
        if (!screening.getMovie().isPublished()) {
            throw new ScreeningNotFoundException(screeningId);
        }

        // ON CONFLICT не прерывает транзакцию: следующий SELECT видит победителя при READ
        // COMMITTED.
        int inserted =
                bookings.insertOperation(
                        userId, screeningId, UUID.randomUUID(), clock.instant(), operationId);
        Booking booking = bookings.findByUserIdAndOperationId(userId, operationId).orElseThrow();
        if (inserted == 0) {
            return replay(booking, screeningId, selected);
        }
        Instant now = clock.instant();
        if (ScreeningLayoutService.bookingState(screening, now) != State.OPEN) {
            throw new BookingConflictException("Сеанс больше недоступен для бронирования.");
        }
        booking.setCreatedAt(now);
        List<ScreeningSeat> places = seats.findAllByScreeningIdAndIdIn(screeningId, selected);
        if (places.size() != selected.size()) {
            throw new InputValidationException("Выбранные места не принадлежат этому сеансу.");
        }
        if (places.stream().anyMatch(place -> place.getCurrentBookingItem() != null)) {
            throw new BookingConflictException(
                    "Одно или несколько мест уже заняты. Выберите другие места.");
        }
        for (ScreeningSeat place : places) {
            BookingItem item = new BookingItem();
            item.setBooking(booking);
            item.setScreening(screening);
            item.setScreeningSeat(place);
            item.setPrice(screening.getPrice());
            place.setCurrentBookingItem(items.save(item));
        }
        return booking.getId();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancel(String login, long bookingId) {
        long screeningId =
                bookings.findOwnedScreeningId(bookingId, login)
                        .orElseThrow(() -> new BookingNotFoundException(bookingId));
        Screening screening = lockScreening(screeningId);
        Booking booking =
                bookings.findByIdAndUserLogin(bookingId, login)
                        .orElseThrow(() -> new BookingNotFoundException(bookingId));
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return;
        }
        Instant now = clock.instant();
        if (screening.getStatus() != ScreeningStatus.SCHEDULED
                || !now.isBefore(screening.getStartsAt())) {
            throw new BookingConflictException("Бронь можно отменить только до начала сеанса.");
        }
        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(now.isBefore(booking.getCreatedAt()) ? booking.getCreatedAt() : now);
        booking.setCancellationReason("Отменена пользователем");
        seats.clearBookingAssignments(screeningId, bookingId);
    }

    private Screening lockScreening(long id) {
        return screenings
                .findByIdForUpdate(id)
                .orElseThrow(() -> new ScreeningNotFoundException(id));
    }

    private long replay(Booking booking, long screeningId, Set<Long> selected) {
        if (booking.getScreening().getId() == screeningId) {
            Set<Long> original =
                    items.findAllForBookings(List.of(booking.getId())).stream()
                            .map(item -> item.getScreeningSeat().getId())
                            .collect(Collectors.toSet());
            if (original.equals(selected)) {
                return booking.getId();
            }
        }
        throw new BookingConflictException("Эта операция уже использована для другой заявки.");
    }

    private Set<Long> validate(List<Long> placeIds, UUID operationId) {
        if (operationId == null || placeIds == null || placeIds.isEmpty()) {
            throw new InputValidationException(
                    "Выберите хотя бы одно место и повторите отправку формы.");
        }
        Set<Long> selected = new HashSet<>();
        for (Long id : placeIds) {
            if (id == null || id <= 0 || !selected.add(id)) {
                throw new InputValidationException(
                        "Выбранные места должны иметь разные корректные идентификаторы.");
            }
        }
        return selected;
    }
}
