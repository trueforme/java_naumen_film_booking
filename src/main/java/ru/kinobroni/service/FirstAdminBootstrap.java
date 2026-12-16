package ru.kinobroni.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Role;
import ru.kinobroni.repository.UserRepository;

/** При запуске создаёт первого администратора из переменных окружения, если это нужно. */
@Component
public class FirstAdminBootstrap implements ApplicationRunner {

    private final Environment environment;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final RegistrationService registration;

    public FirstAdminBootstrap(
            Environment environment,
            JdbcTemplate jdbc,
            UserRepository users,
            RegistrationService registration) {
        this.environment = environment;
        this.jdbc = jdbc;
        this.users = users;
        this.registration = registration;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments arguments) {
        String login = environment.getProperty("BOOTSTRAP_ADMIN_LOGIN", "");
        String password = environment.getProperty("BOOTSTRAP_ADMIN_PASSWORD", "");
        if (login.isEmpty() && password.isEmpty()) {
            return;
        }
        if (login.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "Для создания администратора нужны BOOTSTRAP_ADMIN_LOGIN и BOOTSTRAP_ADMIN_PASSWORD.");
        }

        // Сериализует создание первого администратора при параллельном запуске экземпляров.
        jdbc.execute("LOCK TABLE users IN SHARE ROW EXCLUSIVE MODE");
        if (users.existsByRole(Role.ADMIN)) {
            return;
        }
        try {
            registration.createAccount(login, password, Role.ADMIN);
        } catch (InputValidationException error) {
            throw new IllegalStateException(
                    "Не удалось создать администратора: " + error.getMessage());
        }
    }
}
