package ru.kinobroni.web.admin;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.ModelAndView;

import ru.kinobroni.web.AdminError;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.Map;

@ControllerAdvice(basePackageClasses = AdminHomeController.class)
public class AdminPageAdvice {

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneOffset.UTC);

    private static final DateTimeFormatter SCREENING_TIME_FORMAT =
            new DateTimeFormatterBuilder()
                    .appendPattern("dd.MM.yyyy HH:mm:ss")
                    .appendFraction(ChronoField.NANO_OF_SECOND, 0, 6, true)
                    .toFormatter()
                    .withZone(ZoneOffset.UTC);

    @ModelAttribute("screeningTimeFormat")
    public DateTimeFormatter screeningTimeFormat() {
        return SCREENING_TIME_FORMAT;
    }

    @ModelAttribute("activeSection")
    public String activeSection() {
        return "admin";
    }

    @ModelAttribute("dateTimeFormat")
    public DateTimeFormatter dateTimeFormat() {
        return DATE_TIME_FORMAT;
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView handle(Exception exception) {
        AdminError error = AdminError.from(exception);
        return new ModelAndView(
                "error",
                Map.of("status", error.status(), "errorDetail", error.message()),
                HttpStatusCode.valueOf(error.status()));
    }
}
