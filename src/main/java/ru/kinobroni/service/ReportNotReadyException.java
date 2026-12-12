package ru.kinobroni.service;

public class ReportNotReadyException extends IllegalStateException {

    public ReportNotReadyException(long reportId) {
        super("Отчёт " + reportId + " ещё не готов к скачиванию");
    }
}
