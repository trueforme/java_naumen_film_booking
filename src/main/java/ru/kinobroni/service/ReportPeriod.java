package ru.kinobroni.service;

import ru.kinobroni.domain.Report;

import java.time.LocalDate;

/**
 * Проверенный включительный период формирования отчёта.
 *
 * @param from начальная дата периода включительно
 * @param to конечная дата периода включительно
 */
record ReportPeriod(LocalDate from, LocalDate to) {

    static ReportPeriod read(Report report) {
        return new ReportPeriod(parameterDate(report, "from"), parameterDate(report, "to"));
    }

    private static LocalDate parameterDate(Report report, String name) {
        Object value = report.getParameters().get(name);
        if (!(value instanceof String text)) {
            throw new IllegalStateException("Некорректные параметры сохранённого отчёта");
        }
        return LocalDate.parse(text);
    }
}
