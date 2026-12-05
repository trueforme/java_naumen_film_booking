package ru.kinobroni.service.dto;

import java.util.List;

/** Схема зала с местами, сгруппированными по рядам. */
public record HallLayout(HallSummary hall, List<Row> rows) {

    public HallLayout {
        rows = List.copyOf(rows);
    }

    public record Row(int number, List<SeatPosition> seats) {

        public Row {
            seats = List.copyOf(seats);
        }
    }

    public record SeatPosition(long id, int number) {
    }
}
