package ru.kinobroni.service;

public class HallNotFoundException extends RuntimeException {

    public HallNotFoundException(long hallId) {
        super("Зал " + hallId + " не найден");
    }
}
