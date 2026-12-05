package ru.kinobroni.service.dto;

/** Краткие данные зала для списка. */
public record HallSummary(long id, String name, boolean archived) {
}
