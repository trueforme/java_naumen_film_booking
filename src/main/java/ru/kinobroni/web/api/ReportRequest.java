package ru.kinobroni.web.api;

import java.time.LocalDate;

/**
 * Запрос на формирование отчёта за включительный диапазон дат.
 *
 * @param from начальная дата периода включительно
 * @param to конечная дата периода включительно
 */
public record ReportRequest(LocalDate from, LocalDate to) {}
