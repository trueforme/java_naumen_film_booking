package ru.kinobroni.service;

public class HallConflictException extends IllegalStateException {

    public HallConflictException(String message) {
        super(message);
    }
}
