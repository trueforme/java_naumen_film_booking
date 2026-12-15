package ru.kinobroni.service;

/** Сообщает, что запрошенный отчёт не существует или недоступен пользователю. */
public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException(long reportId) {
        super("Отчёт " + reportId + " не найден");
    }
}
