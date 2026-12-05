package ru.kinobroni.service;

public class BookingNotFoundException extends RuntimeException {

    public BookingNotFoundException(long bookingId) {
        super("Бронирование " + bookingId + " не найдено");
    }
}
