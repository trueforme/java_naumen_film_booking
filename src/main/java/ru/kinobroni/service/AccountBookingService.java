package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingItemRepository.BookingTotalsRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.service.dto.AccountBookingView;
import ru.kinobroni.service.dto.AccountBookingView.Place;
import ru.kinobroni.service.dto.AccountBookingView.Summary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Читает историю бронирований текущего пользователя и их места. */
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

    public Page<Summary> list(String login, int page) {
        if (page < 0 || (long) page * PAGE_SIZE > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы.");
        }
        var request =
                PageRequest.of(page, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var result = bookings.findAllByUserLogin(login, request);
        if (result.isEmpty()) {
            return new PageImpl<>(List.of(), request, result.getTotalElements());
        }
        var totals =
                items.findTotals(result.stream().map(Booking::getId).toList()).stream()
                        .collect(
                                Collectors.toMap(
                                        BookingTotalsRepository::getBookingId,
                                        Function.identity()));
        return result.map(
                booking -> {
                    var screening = booking.getScreening();
                    var total = totals.get(booking.getId());
                    return new Summary(
                            booking.getId(),
                            booking.getNumber(),
                            screening.getMovie().getTitle(),
                            screening.getHall().getName(),
                            screening.getStartsAt(),
                            booking.getStatus() == BookingStatus.CANCELLED,
                            booking.getCancellationReason(),
                            total == null ? 0 : total.getSeatCount(),
                            total == null ? BigDecimal.ZERO : total.getTotalPrice());
                });
    }

    public AccountBookingView get(String login, long id) {
        Booking booking =
                bookings.findByIdAndUserLogin(id, login)
                        .orElseThrow(() -> new BookingNotFoundException(id));
        List<Place> places =
                items.findAllForBookings(List.of(id)).stream()
                        .map(
                                item -> {
                                    var seat = item.getScreeningSeat().getSeat();
                                    return new Place(
                                            seat.getRowNumber(),
                                            seat.getSeatNumber(),
                                            item.getPrice());
                                })
                        .toList();
        return toView(booking, places, clock.instant());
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
