package ru.kinobroni.domain;

/** Состояние асинхронного формирования отчёта. */
public enum ReportStatus {
    PENDING,
    PROCESSING,
    READY,
    FAILED
}
