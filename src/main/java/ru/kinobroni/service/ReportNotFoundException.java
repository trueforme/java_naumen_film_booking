package ru.kinobroni.service;

public class ReportNotFoundException extends RuntimeException {

    public ReportNotFoundException(long reportId) {
        super("Отчёт " + reportId + " не найден");
    }
}
