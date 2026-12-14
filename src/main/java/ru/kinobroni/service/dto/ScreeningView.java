package ru.kinobroni.service.dto;

import ru.kinobroni.domain.ScreeningStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record ScreeningView(
        long id,
        long movieId,
        String movieTitle,
        long hallId,
        String hallName,
        Instant startsAt,
        Instant endsAt,
        BigDecimal price,
        ScreeningStatus status,
        long version) {}
