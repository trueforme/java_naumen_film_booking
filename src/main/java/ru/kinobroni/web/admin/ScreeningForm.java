package ru.kinobroni.web.admin;

import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Данные HTML-формы создания сеанса.
 *
 * @param movieId идентификатор фильма
 * @param hallId идентификатор зала
 * @param startsAt время начала
 * @param price цена
 */
public record ScreeningForm(
        Long movieId,
        Long hallId,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startsAt,
        BigDecimal price) {}
