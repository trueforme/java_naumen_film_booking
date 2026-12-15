package ru.kinobroni.service;

/** Сообщает, что запрошенный фильм не существует. */
public class MovieNotFoundException extends RuntimeException {

    public MovieNotFoundException(long id) {
        super("Фильм не найден: " + id);
    }
}
