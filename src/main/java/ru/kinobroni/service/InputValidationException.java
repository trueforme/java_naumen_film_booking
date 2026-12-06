package ru.kinobroni.service;

/** Ошибка входных данных с сообщением для пользователя. */
public class InputValidationException extends IllegalArgumentException {

    private final String field;

    public InputValidationException(String message) {
        this(null, message);
    }

    public InputValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
