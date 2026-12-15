package ru.kinobroni.service;

/** Сообщает, что запрошенный зал не существует. */
public class HallNotFoundException extends RuntimeException {

    public HallNotFoundException(long hallId) {
        super("Зал " + hallId + " не найден");
    }
}
