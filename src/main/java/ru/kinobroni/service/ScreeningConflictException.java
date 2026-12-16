package ru.kinobroni.service;

/** Сообщает о конфликте расписания или состояния сеанса. */
public class ScreeningConflictException extends RuntimeException {

    public ScreeningConflictException(String message) {
        super(message);
    }
}
