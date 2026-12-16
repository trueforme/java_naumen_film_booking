package ru.kinobroni.web.api;

import ru.kinobroni.service.InputValidationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * Запрос на создание сеанса с началом в формате ISO 8601.
 *
 * @param movieId идентификатор фильма
 * @param hallId идентификатор зала
 * @param startsAt время начала
 * @param price цена
 */
public record ScreeningRequest(Long movieId, Long hallId, String startsAt, BigDecimal price) {

    public Instant startInstant() {
        return parseStart(startsAt);
    }

    static Instant parseStart(String startsAt) {
        try {
            return startsAt == null ? null : OffsetDateTime.parse(startsAt).toInstant();
        } catch (DateTimeParseException error) {
            throw new InputValidationException(
                    "startsAt", "Укажите время начала в ISO 8601 с часовым смещением или Z");
        }
    }
}
