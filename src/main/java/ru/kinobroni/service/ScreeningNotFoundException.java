package ru.kinobroni.service;

public class ScreeningNotFoundException extends RuntimeException {

    public ScreeningNotFoundException(long id) {
        super("Сеанс не найден: " + id);
    }
}
