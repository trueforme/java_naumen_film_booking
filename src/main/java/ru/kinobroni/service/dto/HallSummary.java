package ru.kinobroni.service.dto;

/**
 * Данные зала; редактирование блокируется при архивировании или наличии сеансов.
 *
 * @param id идентификатор
 * @param name значение компонента
 * @param archived признак нахождения в архиве
 * @param editingLocked признак запрета редактирования
 */
public record HallSummary(long id, String name, boolean archived, boolean editingLocked) {}
