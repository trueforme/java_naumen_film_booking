package ru.kinobroni.service;

import java.util.Locale;

/** Единое правило сравнения логинов при входе и регистрации. */
public final class LoginNormalizer {

    private LoginNormalizer() {}

    /**
     * Убирает пробелы по краям и приводит логин к нижнему регистру независимо от системной локали.
     */
    public static String normalize(String login) {
        return login.strip().toLowerCase(Locale.ROOT);
    }
}
