package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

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

    public record Place(int row, int number, BigDecimal price) {}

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
