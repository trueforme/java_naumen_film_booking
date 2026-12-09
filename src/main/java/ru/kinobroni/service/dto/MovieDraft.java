package ru.kinobroni.service.dto;

import java.math.BigDecimal;

public record MovieDraft(
        String title,
        String description,
        String genre,
        BigDecimal durationMinutes,
        BigDecimal ageRating,
        Boolean published) {}
