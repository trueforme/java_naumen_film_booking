package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;

/** Данные бронирования с историческими местами и ценами. */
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

    public record UserInfo(long id, String login) {
    }

    public record ScreeningInfo(
            long id, String movieTitle, String hallName,
            Instant startsAt, Instant endsAt, ScreeningStatus status) {
    }

    public record BookedSeat(long seatId, int rowNumber, int seatNumber, BigDecimal price) {
    }
}
