package ru.kinobroni.service.dto;

public record MovieView(
        long id,
        String title,
        String description,
        String genre,
        int durationMinutes,
        int ageRating,
        boolean published) {}
