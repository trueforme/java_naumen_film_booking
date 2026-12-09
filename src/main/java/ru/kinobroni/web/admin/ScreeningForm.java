package ru.kinobroni.web.admin;

import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ScreeningForm(
        Long movieId,
        Long hallId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
        BigDecimal price) {}
