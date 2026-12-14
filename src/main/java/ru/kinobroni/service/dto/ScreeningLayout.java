package ru.kinobroni.service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ScreeningLayout(
        long id,
        long version,
        String movieTitle,
        String hallName,
        Instant startsAt,
        BigDecimal price,
        State state,
        List<Row> rows) {

    public enum State {
        OPEN,
        CLOSED,
        CANCELLED
    }

    public record Row(int number, List<Place> places) {}

    public record Place(long id, int number, boolean available) {}

    public boolean hasAvailablePlaces() {
        return rows.stream().flatMap(row -> row.places().stream()).anyMatch(Place::available);
    }
}
