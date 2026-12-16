package ru.kinobroni.service.dto;

import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Данные бронирования с историческими местами и ценами.
 *
 * @param id идентификатор
 * @param number публичный номер
 * @param status текущее состояние
 * @param createdAt время создания
 * @param cancelledAt время отмены или {@code null}
 * @param cancellationReason причина отмены или {@code null}
 * @param user владелец бронирования
 * @param screening данные сеанса
 * @param seats забронированные места
 * @param totalPrice итоговая стоимость
 */
public record BookingView(
        long id,
        UUID number,
        BookingStatus status,
        Instant createdAt,
        Instant cancelledAt,
        String cancellationReason,
        UserInfo user,
        ScreeningInfo screening,
        List<BookedSeat> seats,
        BigDecimal totalPrice) {

    public BookingView {
        seats = List.copyOf(seats);
    }

    /**
     * Краткие данные владельца бронирования.
     *
     * @param id идентификатор
     * @param login логин пользователя
     */
    public record UserInfo(long id, String login) {}

    /**
     * Краткие данные сеанса, сохранённые в представлении бронирования.
     *
     * @param id идентификатор
     * @param movieTitle название фильма
     * @param hallName название зала
     * @param startsAt время начала
     * @param endsAt время окончания
     * @param status текущее состояние
     */
    public record ScreeningInfo(
            long id,
            String movieTitle,
            String hallName,
            Instant startsAt,
            Instant endsAt,
            ScreeningStatus status) {}

    /**
     * Место бронирования с исторической ценой.
     *
     * @param seatId идентификатор места
     * @param rowNumber номер ряда
     * @param seatNumber номер места
     * @param price цена
     */
    public record BookedSeat(long seatId, int rowNumber, int seatNumber, BigDecimal price) {}
}
