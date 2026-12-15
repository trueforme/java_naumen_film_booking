package ru.kinobroni.web.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.kinobroni.service.BookingQueryService;
import ru.kinobroni.service.dto.BookingView;

/** REST API чтения бронирований для администратора. */
@RestController
@RequestMapping("/api/admin/bookings")
public class AdminBookingApiController {

    private final BookingQueryService bookings;

    public AdminBookingApiController(BookingQueryService bookings) {
        this.bookings = bookings;
    }

    @GetMapping
    public PageResponse<BookingView> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(bookings.listBookings(page, size));
    }

    @GetMapping("/{id}")
    public BookingView get(@PathVariable long id) {
        return bookings.getBooking(id);
    }
}
