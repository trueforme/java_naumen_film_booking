package ru.kinobroni.web;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.PostgresTestConfiguration;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
@Transactional
class LoginIntegrationTests {

    private static final String PASSWORD = "test account password";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;

    @BeforeEach
    void createAccounts() {
        String hash = passwords.encode(PASSWORD);
        jdbc.update(
                """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES ('admin', ?, 'ADMIN', now()), ('viewer', ?, 'USER', now())
                """,
                hash,
                hash);
    }

    @Test
    void adminReturnsToRequestedPageAndCanAccessApi() throws Exception {
        var guest =
                mvc.perform(get("/admin"))
                        .andExpect(redirectedUrl("http://localhost/login"))
                        .andReturn()
                        .getRequest();
        var session = (MockHttpSession) guest.getSession(false);
        assertNotNull(session);
        mvc.perform(
                        post("/login")
                                .session(session)
                                .with(csrf())
                                .param("username", "  ADMIN  ")
                                .param("password", PASSWORD))
                .andExpect(authenticated().withUsername("admin").withRoles("ADMIN"))
                .andExpect(redirectedUrl("http://localhost/admin?continue"));
        mvc.perform(get("/admin").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/logout\"")));
        mvc.perform(get("/api/admin/halls").session(session)).andExpect(status().isOk());
    }

    @Test
    void regularUserCanSignInAndSignOutButCannotAccessAdminRoutes() throws Exception {
        var login =
                mvc.perform(formLogin().user("viewer").password(PASSWORD))
                        .andExpect(authenticated().withUsername("viewer").withRoles("USER"))
                        .andReturn()
                        .getRequest();
        var session = (MockHttpSession) login.getSession(false);
        assertNotNull(session);
        mvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(">viewer</span>")))
                .andExpect(content().string(containsString(">Выйти</button>")));
        mvc.perform(get("/admin").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/halls").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(redirectedUrl("/login?logout"))
                .andExpect(unauthenticated());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
    }

    @Test
    void unknownLoginAndWrongPasswordHaveTheSameResponse() throws Exception {
        mvc.perform(formLogin().user("viewer").password("wrong"))
                .andExpect(redirectedUrl("/login?error"))
                .andExpect(unauthenticated());
        mvc.perform(formLogin().user("unknown").password(PASSWORD))
                .andExpect(redirectedUrl("/login?error"))
                .andExpect(unauthenticated());
        mvc.perform(get("/login").param("error", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Неверный логин или пароль")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void rejectsLoginWithoutCsrf() throws Exception {
        mvc.perform(post("/login").param("username", "viewer").param("password", PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(unauthenticated());
    }
}
