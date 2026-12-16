package ru.kinobroni.service.dto;

import java.util.List;

/**
 * Схема зала с местами, сгруппированными по рядам.
 *
 * @param hall краткие данные зала
 * @param rows строки представления
 */
public record HallLayout(HallSummary hall, List<Row> rows) {

    public HallLayout {
        rows = List.copyOf(rows);
    }

    /**
     * Ряд схемы зала.
     *
     * @param number публичный номер
     * @param seats забронированные места
     */
    public record Row(int number, List<SeatPosition> seats) {

        public Row {
            seats = List.copyOf(seats);
        }
    }

    /**
     * Место в ряду схемы зала.
     *
     * @param id идентификатор
     * @param number публичный номер
     */
    public record SeatPosition(long id, int number) {}
}
