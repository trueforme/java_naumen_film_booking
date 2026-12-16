package ru.kinobroni.service;

import java.util.Locale;

/** Приводит пользовательские логины к единому виду перед сравнением и сохранением. */
public final class LoginNormalizer {

    private LoginNormalizer() {}

    public static String normalize(String login) {
        return login.strip().toLowerCase(Locale.ROOT);
    }
}
