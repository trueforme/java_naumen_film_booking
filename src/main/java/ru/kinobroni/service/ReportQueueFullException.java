package ru.kinobroni.service;

/** Сообщает, что очередь формирования отчётов достигла заданной ёмкости. */
public class ReportQueueFullException extends RuntimeException {

    public ReportQueueFullException() {
        super("Очередь отчётов заполнена. Повторите запрос позже");
    }
}
