package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Подробное представление бронирования в личном кабинете пользователя.
 *
 * @param id идентификатор
 * @param number публичный номер
 * @param movieTitle название фильма
 * @param hallName название зала
 * @param startsAt время начала
 * @param cancelled признак отмены
 * @param canCancel признак возможности отмены
 * @param cancellationReason причина отмены или {@code null}
 * @param places места
 * @param totalPrice итоговая стоимость
 */
public record AccountBookingView(
        long id,
        UUID number,
        String movieTitle,
        String hallName,
        Instant startsAt,
        boolean cancelled,
        boolean canCancel,
        String cancellationReason,
        List<Place> places,
        BigDecimal totalPrice) {

    /**
     * Забронированное место с зафиксированной ценой.
     *
     * @param row номер ряда
     * @param number публичный номер
     * @param price цена
     */
    public record Place(int row, int number, BigDecimal price) {}

    /**
     * Краткие данные бронирования для списка личного кабинета.
     *
     * @param id идентификатор
     * @param number публичный номер
     * @param movieTitle название фильма
     * @param hallName название зала
     * @param startsAt время начала
     * @param cancelled признак отмены
     * @param cancellationReason причина отмены или {@code null}
     * @param seatCount количество мест
     * @param totalPrice итоговая стоимость
     */
    public record Summary(
            long id,
            UUID number,
            String movieTitle,
            String hallName,
            Instant startsAt,
            boolean cancelled,
            String cancellationReason,
            long seatCount,
            BigDecimal totalPrice) {}
}
