package ru.kinobroni.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.domain.Role;
import ru.kinobroni.repository.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
@Transactional
class RegistrationIntegrationTests {

    private static final String PASSWORD = "  тестовый пароль  ";

    @Autowired private MockMvc mvc;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder passwords;

    @Test
    void showsRegistrationFormWithCsrf() throws Exception {
        mvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void registersNormalizedUserWithHashedPasswordAndIgnoresRequestedRole() throws Exception {
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", "  NEWUSER  ")
                                .param("password", PASSWORD)
                                .param("role", "ADMIN"))
                .andExpect(redirectedUrl("/login"))
                .andExpect(flash().attributeExists("successMessage"))
                .andExpect(unauthenticated());

        var account = users.findByLogin("newuser").orElseThrow();
        assertEquals(Role.USER, account.getRole());
        assertNotEquals(PASSWORD, account.getPasswordHash());
        assertTrue(passwords.matches(PASSWORD, account.getPasswordHash()));
        mvc.perform(formLogin().user("NEWUSER").password(PASSWORD))
                .andExpect(authenticated().withUsername("newuser").withRoles("USER"));
    }

    @Test
    void rejectsDuplicateNormalizedLoginWithoutReturningPassword() throws Exception {
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", "viewer")
                                .param("password", PASSWORD))
                .andExpect(redirectedUrl("/login"));
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", " VIEWER ")
                                .param("password", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Этот логин уже занят")))
                .andExpect(content().string(not(containsString(PASSWORD))));
    }

    @Test
    void rejectsPasswordsOverBcryptByteLimit() throws Exception {
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", "viewer")
                                .param("password", "я".repeat(37)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Пароль слишком длинный")))
                .andExpect(content().string(not(containsString("72 байта"))));
        assertTrue(users.findByLogin("viewer").isEmpty());
    }

    @Test
    void rejectsInvalidLoginAndShortPassword() throws Exception {
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", "   ")
                                .param("password", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Логин должен содержать")));
        mvc.perform(
                        post("/register")
                                .with(csrf())
                                .param("login", "viewer")
                                .param("password", "short"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("не менее 8 символов")));
        assertTrue(users.findByLogin("viewer").isEmpty());
    }

    @Test
    void rejectsRegistrationWithoutCsrf() throws Exception {
        mvc.perform(post("/register").param("login", "viewer").param("password", PASSWORD))
                .andExpect(status().isForbidden());
        assertTrue(users.findByLogin("viewer").isEmpty());
    }
}
