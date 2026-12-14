package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record MovieCatalogView(MovieSummary movie, String description, List<Showtime> showtimes) {

    public record MovieSummary(
            long id, String title, String genre, int durationMinutes, int ageRating) {}

    public record Showtime(
            long id, Instant startsAt, String hallName, BigDecimal price, boolean hasFreeSeats) {}
}
