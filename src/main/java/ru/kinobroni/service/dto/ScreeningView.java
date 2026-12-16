package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Административное представление сеанса и версии его данных.
 *
 * @param id идентификатор
 * @param movieId идентификатор фильма
 * @param movieTitle название фильма
 * @param hallId идентификатор зала
 * @param hallName название зала
 * @param startsAt время начала
 * @param endsAt время окончания
 * @param price цена
 * @param status текущее состояние
 * @param version версия данных для оптимистической блокировки
 */
public record ScreeningView(
        long id,
        long movieId,
        String movieTitle,
        long hallId,
        String hallName,
        Instant startsAt,
        Instant endsAt,
        BigDecimal price,
        ScreeningStatusView status,
        long version) {}
