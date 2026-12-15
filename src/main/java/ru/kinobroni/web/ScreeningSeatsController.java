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

import ru.kinobroni.service.BookingConflictException;
import ru.kinobroni.service.BookingService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.ScreeningLayoutService;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/** Отображает схему сеанса и принимает запросы на бронирование мест. */
@Controller
@RequestMapping("/screenings/{screeningId}/seats")
public class ScreeningSeatsController {

    private final ScreeningLayoutService layouts;
    private final BookingService bookings;

    public ScreeningSeatsController(ScreeningLayoutService layouts, BookingService bookings) {
        this.layouts = layouts;
        this.bookings = bookings;
    }

    @GetMapping
    public ModelAndView show(@PathVariable long screeningId) {
        return layout(screeningId, HttpStatus.OK, null);
    }

    @GetMapping("/select")
    public RedirectView select(@PathVariable long screeningId) {
        return new RedirectView("/screenings/" + screeningId + "/seats", true);
    }

    @PostMapping
    public ModelAndView create(
            @PathVariable long screeningId,
            @RequestParam(name = "screeningSeatId", required = false) List<Long> placeIds,
            @RequestParam(required = false) UUID operationId,
            @RequestParam(required = false) Long expectedVersion,
            Principal principal) {
        try {
            long id =
                    bookings.create(
                            principal.getName(),
                            screeningId,
                            placeIds,
                            operationId,
                            expectedVersion);
            RedirectView redirect = new RedirectView("/account/bookings/" + id, true);
            redirect.setStatusCode(HttpStatus.SEE_OTHER);
            return new ModelAndView(redirect);
        } catch (BookingConflictException exception) {
            return layout(screeningId, HttpStatus.CONFLICT, exception.getMessage());
        } catch (InputValidationException exception) {
            return layout(screeningId, HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    private ModelAndView layout(long id, HttpStatus status, String error) {
        ModelAndView page = new ModelAndView("screenings/seats", status);
        page.addObject("layout", layouts.get(id));
        page.addObject("operationId", UUID.randomUUID());
        page.addObject("bookingError", error);
        return page;
    }
}
