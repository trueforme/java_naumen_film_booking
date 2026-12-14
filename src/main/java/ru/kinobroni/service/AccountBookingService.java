package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.service.dto.AccountBookingView;
import ru.kinobroni.service.dto.AccountBookingView.Place;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AccountBookingService {

    private static final int PAGE_SIZE = 20;

    private final BookingRepository bookings;
    private final BookingItemRepository items;
    private final Clock clock;

    public AccountBookingService(
            BookingRepository bookings, BookingItemRepository items, Clock clock) {
        this.bookings = bookings;
        this.items = items;
        this.clock = clock;
    }

    public Page<AccountBookingView> list(String login, int page) {
        if (page < 0 || (long) page * PAGE_SIZE > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы.");
        }
        var request =
                PageRequest.of(page, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var result = bookings.findAllByUserLogin(login, request);
        var places = loadPlaces(result.stream().map(Booking::getId).toList());
        Instant now = clock.instant();
        return result.map(
                booking -> toView(booking, places.getOrDefault(booking.getId(), List.of()), now));
    }

    public AccountBookingView get(String login, long id) {
        Booking booking =
                bookings.findByIdAndUserLogin(id, login)
                        .orElseThrow(() -> new BookingNotFoundException(id));
        return toView(
                booking, loadPlaces(List.of(id)).getOrDefault(id, List.of()), clock.instant());
    }

    private Map<Long, List<Place>> loadPlaces(List<Long> ids) {
        Map<Long, List<Place>> places = new HashMap<>();
        if (!ids.isEmpty()) {
            for (var item : items.findAllForBookings(ids)) {
                var seat = item.getScreeningSeat().getSeat();
                places.computeIfAbsent(item.getBooking().getId(), id -> new ArrayList<>())
                        .add(new Place(seat.getRowNumber(), seat.getSeatNumber(), item.getPrice()));
            }
        }
        return places;
    }

    private AccountBookingView toView(Booking booking, List<Place> places, Instant now) {
        var screening = booking.getScreening();
        boolean cancelled = booking.getStatus() == BookingStatus.CANCELLED;
        boolean canCancel =
                !cancelled
                        && screening.getStatus() == ScreeningStatus.SCHEDULED
                        && now.isBefore(screening.getStartsAt());
        BigDecimal total =
                places.stream().map(Place::price).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new AccountBookingView(
                booking.getId(),
                booking.getNumber(),
                screening.getMovie().getTitle(),
                screening.getHall().getName(),
                screening.getStartsAt(),
                cancelled,
                canCancel,
                booking.getCancellationReason(),
                List.copyOf(places),
                total);
    }
}
