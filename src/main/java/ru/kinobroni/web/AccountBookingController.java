package ru.kinobroni.web;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;

import ru.kinobroni.service.AccountBookingService;
import ru.kinobroni.service.BookingConflictException;
import ru.kinobroni.service.BookingService;

import java.security.Principal;
import java.util.Map;

/** Отображает историю и детали бронирований текущего пользователя. */
@Controller
@RequestMapping("/account/bookings")
public class AccountBookingController {

    private final AccountBookingService account;
    private final BookingService bookings;

    public AccountBookingController(AccountBookingService account, BookingService bookings) {
        this.account = account;
        this.bookings = bookings;
    }

    @GetMapping
    public ModelAndView list(@RequestParam(defaultValue = "0") int page, Principal principal) {
        return new ModelAndView(
                "account/bookings/list", "page", account.list(principal.getName(), page));
    }

    @GetMapping("/{id}")
    public ModelAndView details(@PathVariable long id, Principal principal) {
        return new ModelAndView(
                "account/bookings/details", "booking", account.get(principal.getName(), id));
    }

    @PostMapping("/{id}/cancel")
    public ModelAndView cancel(@PathVariable long id, Principal principal) {
        String login = principal.getName();
        try {
            bookings.cancel(login, id);
        } catch (BookingConflictException exception) {
            return new ModelAndView(
                    "account/bookings/details",
                    Map.of(
                            "booking",
                            account.get(login, id),
                            "bookingError",
                            exception.getMessage()),
                    HttpStatus.CONFLICT);
        }
        RedirectView redirect = new RedirectView("/account/bookings/" + id, true);
        redirect.setStatusCode(HttpStatus.SEE_OTHER);
        return new ModelAndView(redirect);
    }
}
