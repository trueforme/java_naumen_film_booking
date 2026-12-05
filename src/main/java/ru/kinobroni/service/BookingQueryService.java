package ru.kinobroni.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.service.dto.BookingView;

/** Чтение бронирований для административного интерфейса. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class BookingQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final BookingRepository bookings;
    private final BookingItemRepository items;

    public BookingQueryService(BookingRepository bookings, BookingItemRepository items) {
        this.bookings = bookings;
        this.items = items;
    }

    /** Страницы с 0; новые бронирования первыми, при одинаковом времени — по убыванию ID. */
    public Page<BookingView> listBookings(int page, int size) {
        validatePage(page, size);
        PageRequest request = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Booking> result = bookings.findAllForAdmin(request);
        List<Long> bookingIds = result.getContent().stream().map(Booking::getId).toList();
        Map<Long, List<BookingView.BookedSeat>> seatsByBooking = loadSeats(bookingIds);
        return result.map(booking -> toView(booking, seatsByBooking));
    }

    public BookingView getBooking(long bookingId) {
        Booking booking = bookings.findForAdminById(bookingId)
                .orElseThrow(() -> new BookingNotFoundException(bookingId));
        return toView(booking, loadSeats(List.of(bookingId)));
    }

    private void validatePage(int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Размер страницы должен быть от 1 до " + MAX_PAGE_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Недопустимый номер страницы");
        }
    }

    private Map<Long, List<BookingView.BookedSeat>> loadSeats(List<Long> bookingIds) {
        if (bookingIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<BookingView.BookedSeat>> result = new HashMap<>();
        for (BookingItem item : items.findAllForBookings(bookingIds)) {
            Seat seat = item.getScreeningSeat().getSeat();
            BookingView.BookedSeat bookedSeat = new BookingView.BookedSeat(
                    seat.getId(), seat.getRowNumber(), seat.getSeatNumber(), item.getPrice());
            result.computeIfAbsent(item.getBooking().getId(), id -> new ArrayList<>()).add(bookedSeat);
        }
        return result;
    }

    private BookingView toView(Booking booking, Map<Long, List<BookingView.BookedSeat>> seatsByBooking) {
        List<BookingView.BookedSeat> bookedSeats = seatsByBooking.getOrDefault(booking.getId(), List.of());
        Screening screening = booking.getScreening();
        BigDecimal totalPrice = bookedSeats.stream().map(BookingView.BookedSeat::price)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new BookingView(
                booking.getId(), booking.getNumber(), booking.getStatus(), booking.getCreatedAt(),
                booking.getCancelledAt(), booking.getCancellationReason(),
                new BookingView.UserInfo(booking.getUser().getId(), booking.getUser().getLogin()),
                new BookingView.ScreeningInfo(screening.getId(), screening.getMovie().getTitle(),
                        screening.getHall().getName(), screening.getStartsAt(), screening.getEndsAt(),
                        screening.getStatus()),
                bookedSeats, totalPrice);
    }
}
