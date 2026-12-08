package ru.kinobroni.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.domain.Role;
import ru.kinobroni.repository.UserRepository;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class FirstAdminBootstrapTests {

    private static final String PASSWORD = "test account password";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private RegistrationService registration;
    @Autowired private PasswordEncoder passwords;

    @Test
    void createsFirstAdminOnceWithoutChangingPasswordOrAddingAnother() {
        runBootstrap(credentials("  ADMIN  ", PASSWORD));
        var account = users.findByLogin("admin").orElseThrow();
        assertEquals(Role.ADMIN, account.getRole());
        assertNotEquals(PASSWORD, account.getPasswordHash());
        assertTrue(passwords.matches(PASSWORD, account.getPasswordHash()));

        runBootstrap(credentials("admin", "different password"));
        runBootstrap(credentials("another", PASSWORD));
        assertEquals(
                account.getPasswordHash(),
                users.findByLogin("admin").orElseThrow().getPasswordHash());
        assertTrue(users.findByLogin("another").isEmpty());
    }

    @Test
    void requiresBothCredentialsIfConfigured() {
        var env = new MockEnvironment().withProperty("BOOTSTRAP_ADMIN_LOGIN", "admin");
        assertThrows(IllegalStateException.class, () -> runBootstrap(env));
        assertFalse(users.existsByRole(Role.ADMIN));
    }

    @Test
    void skipsWhenNotConfigured() {
        runBootstrap(new MockEnvironment());
        assertFalse(users.existsByRole(Role.ADMIN));
    }

    @Test
    void refusesToOverwriteExistingUser() {
        registration.register("admin", PASSWORD);
        var error =
                assertThrows(
                        IllegalStateException.class,
                        () -> runBootstrap(credentials("ADMIN", "different password")));
        assertTrue(error.getMessage().contains("Этот логин уже занят"));
    }

    private void runBootstrap(MockEnvironment env) {
        new FirstAdminBootstrap(env, jdbc, users, registration)
                .run(new DefaultApplicationArguments());
    }

    private MockEnvironment credentials(String login, String password) {
        return new MockEnvironment()
                .withProperty("BOOTSTRAP_ADMIN_LOGIN", login)
                .withProperty("BOOTSTRAP_ADMIN_PASSWORD", password);
    }
}
