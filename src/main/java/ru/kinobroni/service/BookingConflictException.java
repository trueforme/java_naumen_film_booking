package ru.kinobroni.service;

/** Сообщает о конфликте, из-за которого бронирование нельзя изменить. */
public class BookingConflictException extends RuntimeException {

    public BookingConflictException(String message) {
        super(message);
    }
}
