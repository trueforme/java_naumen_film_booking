package ru.kinobroni.service;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.UserRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Регистрирует пользователя после нормализации логина и хеширования пароля. */
@Service
public class RegistrationService {

    private static final String UNIQUE_LOGIN_CONSTRAINT = "users_login_key";

    private final UserRepository users;
    private final PasswordEncoder passwords;

    public RegistrationService(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @Transactional
    public void register(String login, String password) {
        createAccount(login, password, Role.USER);
    }

    void createAccount(String login, String password, Role role) {
        String normalized = LoginNormalizer.normalize(login);
        if (normalized.isEmpty()
                || normalized.codePointCount(0, normalized.length()) > 100
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new InputValidationException(
                    "login",
                    "Логин должен содержать от 1 до 100 символов без управляющих символов.");
        }
        if (password.isBlank() || password.codePointCount(0, password.length()) < 8) {
            throw new InputValidationException(
                    "password",
                    "Пароль должен содержать не менее 8 символов и не состоять только из пробелов.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new InputValidationException(
                    "password", "Пароль слишком длинный. Нужен более короткий пароль.");
        }

        var account = new User();
        account.setLogin(normalized);
        account.setPasswordHash(passwords.encode(password));
        account.setRole(role);
        account.setRegisteredAt(Instant.now());
        try {
            users.saveAndFlush(account);
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                    && UNIQUE_LOGIN_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new InputValidationException("login", "Этот логин уже занят.");
            }
            throw error;
        }
    }
}
