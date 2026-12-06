package ru.kinobroni.service.dto;

/** Данные зала; редактирование блокируется при архивировании или наличии сеансов. */
public record HallSummary(long id, String name, boolean archived, boolean editingLocked) {
}
