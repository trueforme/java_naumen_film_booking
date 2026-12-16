package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Схема мест конкретного сеанса, отображаемая при бронировании.
 *
 * @param id идентификатор
 * @param version версия данных для оптимистической блокировки
 * @param movieTitle название фильма
 * @param hallName название зала
 * @param startsAt время начала
 * @param price цена
 * @param state состояние доступности
 * @param rows строки представления
 */
public record ScreeningLayout(
        long id,
        long version,
        String movieTitle,
        String hallName,
        Instant startsAt,
        BigDecimal price,
        State state,
        List<Row> rows) {

    /** Состояние доступности схемы сеанса. */
    public enum State {
        OPEN,
        CLOSED,
        CANCELLED
    }

    /**
     * Ряд мест на схеме сеанса.
     *
     * @param number публичный номер
     * @param places места
     */
    public record Row(int number, List<Place> places) {}

    /**
     * Место сеанса и признак возможности его выбрать.
     *
     * @param id идентификатор
     * @param number публичный номер
     * @param available признак доступности
     */
    public record Place(long id, int number, boolean available) {}

    public boolean hasAvailablePlaces() {
        return rows.stream().flatMap(row -> row.places().stream()).anyMatch(Place::available);
    }
}
