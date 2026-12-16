package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Карточка опубликованного фильма со списком доступных сеансов.
 *
 * @param movie краткие данные фильма
 * @param description описание
 * @param showtimes доступные сеансы
 */
public record MovieCatalogView(MovieSummary movie, String description, List<Showtime> showtimes) {

    /**
     * Краткие данные фильма для публичного каталога.
     *
     * @param id идентификатор
     * @param title название
     * @param genre жанр
     * @param durationMinutes продолжительность в минутах
     * @param ageRating возрастное ограничение
     */
    public record MovieSummary(
            long id, String title, String genre, int durationMinutes, int ageRating) {}

    /**
     * Доступный сеанс фильма в публичном каталоге.
     *
     * @param id идентификатор
     * @param startsAt время начала
     * @param hallName название зала
     * @param price цена
     * @param hasFreeSeats признак наличия свободных мест
     */
    public record Showtime(
            long id, Instant startsAt, String hallName, BigDecimal price, boolean hasFreeSeats) {}
}
