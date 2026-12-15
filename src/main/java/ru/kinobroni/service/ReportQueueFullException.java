package ru.kinobroni.service;

public class ReportQueueFullException extends RuntimeException {

    public ReportQueueFullException() {
        super("Очередь отчётов заполнена. Повторите запрос позже");
    }
}
