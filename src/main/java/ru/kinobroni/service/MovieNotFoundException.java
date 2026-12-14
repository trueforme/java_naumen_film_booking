package ru.kinobroni.service;

public class MovieNotFoundException extends RuntimeException {

    public MovieNotFoundException(long id) {
        super("Фильм не найден: " + id);
    }
}
