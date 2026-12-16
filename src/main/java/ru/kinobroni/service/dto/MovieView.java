package ru.kinobroni.service.dto;

/**
 * Полное административное представление фильма.
 *
 * @param id идентификатор
 * @param title название
 * @param description описание
 * @param genre жанр
 * @param durationMinutes продолжительность в минутах
 * @param ageRating возрастное ограничение
 * @param published признак публикации
 */
public record MovieView(
        long id,
        String title,
        String description,
        String genre,
        int durationMinutes,
        int ageRating,
        boolean published) {}
