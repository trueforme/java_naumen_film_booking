package ru.kinobroni.web.admin;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ru.kinobroni.service.BookingQueryService;

/** Отображает список и детали бронирований в административном интерфейсе. */
@Controller
@RequestMapping("/admin/bookings")
public class AdminBookingController {

    private final BookingQueryService bookings;

    public AdminBookingController(BookingQueryService bookings) {
        this.bookings = bookings;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model) {
        model.addAttribute("page", bookings.listBookings(page, size));
        return "admin/bookings/list";
    }

    @GetMapping("/{id}")
    public String details(@PathVariable long id, Model model) {
        model.addAttribute("booking", bookings.getBooking(id));
        return "admin/bookings/details";
    }
}
