package ru.kinobroni.web.admin;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.ModelAndView;

import ru.kinobroni.web.AdminError;
import ru.kinobroni.web.ScreeningTimeFormat;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** Добавляет общие атрибуты и обработку ошибок на административных страницах. */
@ControllerAdvice(basePackageClasses = AdminHomeController.class)
public class AdminPageAdvice {

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneOffset.UTC);

    @ModelAttribute("screeningTimeFormat")
    public DateTimeFormatter screeningTimeFormat() {
        return ScreeningTimeFormat.UTC;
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
    public ModelAndView handle(Exception exception, HttpServletRequest request) {
        AdminError error = AdminError.from(exception, request);
        return new ModelAndView(
                "error",
                Map.of("status", error.status(), "errorDetail", error.message()),
                HttpStatusCode.valueOf(error.status()));
    }
}
