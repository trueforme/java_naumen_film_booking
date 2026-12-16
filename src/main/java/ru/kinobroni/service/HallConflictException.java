package ru.kinobroni.service;

/** Сообщает о состоянии зала, несовместимом с запрошенной операцией. */
public class HallConflictException extends IllegalStateException {

    public HallConflictException(String message) {
        super(message);
    }
}
