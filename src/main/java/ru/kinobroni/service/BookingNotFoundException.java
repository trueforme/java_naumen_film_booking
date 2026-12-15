package ru.kinobroni.service;

/** Сообщает, что запрошенное бронирование не существует. */
public class BookingNotFoundException extends RuntimeException {

    public BookingNotFoundException(long bookingId) {
        super("Бронирование " + bookingId + " не найдено");
    }
}
