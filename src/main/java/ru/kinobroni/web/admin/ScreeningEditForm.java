package ru.kinobroni.web.admin;

import java.math.BigDecimal;

/**
 * Данные HTML-формы изменения существующего сеанса с оптимистической версией.
 *
 * @param hallId идентификатор зала
 * @param startsAt время начала
 * @param price цена
 * @param expectedVersion ожидаемая версия данных
 */
public record ScreeningEditForm(
        Long hallId, String startsAt, BigDecimal price, Long expectedVersion) {}
