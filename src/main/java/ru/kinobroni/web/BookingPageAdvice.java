package ru.kinobroni.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.ModelAndView;

import ru.kinobroni.service.BookingNotFoundException;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.ScreeningNotFoundException;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@ControllerAdvice(
        assignableTypes = {ScreeningSeatsController.class, AccountBookingController.class})
public class BookingPageAdvice {

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneOffset.UTC);

    @ModelAttribute("dateTimeFormat")
    public DateTimeFormatter dateTimeFormat() {
        return DATE_TIME_FORMAT;
    }

    @ExceptionHandler({BookingNotFoundException.class, ScreeningNotFoundException.class})
    public ModelAndView notFound() {
        return new ModelAndView("error", Map.of("status", 404), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(InputValidationException.class)
    public ModelAndView badRequest(InputValidationException exception) {
        return new ModelAndView(
                "error",
                Map.of("status", 400, "errorDetail", exception.getMessage()),
                HttpStatus.BAD_REQUEST);
    }
}
