package ru.kinobroni.service.dto;

import java.math.BigDecimal;

/**
 * Проверяемые данные для создания или изменения фильма.
 *
 * @param title название
 * @param description описание
 * @param genre жанр
 * @param durationMinutes продолжительность в минутах
 * @param ageRating возрастное ограничение
 * @param published признак публикации
 */
public record MovieDraft(
        String title,
        String description,
        String genre,
        BigDecimal durationMinutes,
        BigDecimal ageRating,
        Boolean published) {}
