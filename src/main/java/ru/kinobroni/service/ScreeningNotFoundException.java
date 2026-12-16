package ru.kinobroni.service;

/** Сообщает, что запрошенный сеанс не существует. */
public class ScreeningNotFoundException extends RuntimeException {

    public ScreeningNotFoundException(long id) {
        super("Сеанс не найден: " + id);
    }
}
