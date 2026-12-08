package ru.kinobroni.service;

import java.util.Locale;

public final class LoginNormalizer {

    private LoginNormalizer() {}

    public static String normalize(String login) {
        return login.strip().toLowerCase(Locale.ROOT);
    }
}
