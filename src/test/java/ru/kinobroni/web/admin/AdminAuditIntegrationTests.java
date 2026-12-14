package ru.kinobroni.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.dto.AuditEventView;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.stream.LongStream;

@SpringBootTest(properties = "spring.jpa.open-in-view=false")
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
class AdminAuditIntegrationTests {

    private static final String AUDIT = "/admin/audit";
    private static final String ADMIN_LOGIN = "audit-admin";
    private static final Instant NOW = Instant.parse("2029-12-01T10:15:30Z");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean private Clock clock;

    @BeforeEach
    void prepareDatabase() {
        given(clock.instant()).willReturn(NOW);
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
    }

    @Test
    void onlyAdminCanOpenJournal() throws Exception {
        mvc.perform(get(AUDIT))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(get(AUDIT).with(user("viewer").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(admin()))
                .andExpect(status().isOk())
                .andExpect(
                        content().string(containsString("href=\"/admin/audit\">Журнал действий")));
        openJournal(0).andExpect(content().string(containsString("Действий пока нет")));
    }

    @Test
    void pagesEventsInStableOrderAndEscapesUnknownCodes() throws Exception {
        jdbc.update(
                """
                INSERT INTO audit_events(action, entity_type, entity_id, created_at, details)
                SELECT 'EXTERNAL', 'UNKNOWN', n, '2029-12-01 13:15:30+03', '{"internal":"hidden-audit-details"}'
                FROM generate_series(1, 21) AS series(n) ORDER BY n
                """);
        jdbc.update(
                """
                INSERT INTO audit_events(action, entity_type, entity_id, created_at, details)
                VALUES ('<external>', 'UNKNOWN', 22, '2029-12-01 10:00:00+00', '{}'),
                       ('SYSTEM', 'UNKNOWN', NULL, '2029-12-01 09:00:00+00', '{}')
                """);

        var first =
                openJournal(0)
                        .andExpect(content().string(containsString("Страница 1 из 2")))
                        .andExpect(content().string(containsString("href=\"/admin/audit?page=1\"")))
                        .andExpect(content().string(containsString("01.12.2029 10:15:30")))
                        .andExpect(content().string(not(containsString("hidden-audit-details"))));
        assertThat(events(first))
                .extracting(AuditEventView::entityId)
                .containsExactlyElementsOf(
                        LongStream.rangeClosed(2, 21)
                                .boxed()
                                .sorted(Comparator.reverseOrder())
                                .toList());

        var second =
                openJournal(1)
                        .andExpect(content().string(containsString("Страница 2 из 2")))
                        .andExpect(content().string(containsString("href=\"/admin/audit?page=0\"")))
                        .andExpect(content().string(containsString("&lt;external&gt;")))
                        .andExpect(content().string(not(containsString("<external>"))))
                        .andExpect(content().string(containsString(">Система</td>")))
                        .andExpect(content().string(containsString(">—</td>")));
        assertThat(events(second))
                .extracting(AuditEventView::entityId)
                .containsExactly(1L, 22L, null);
        openJournal(2)
                .andExpect(content().string(containsString("На этой странице действий нет.")))
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "href=\"/admin/audit?page=0\">К первой странице")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "abc", "2147483647", "2147483648"})
    void rejectsInvalidPageNumbers(String page) throws Exception {
        mvc.perform(get(AUDIT).param("page", page).with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void showsTheEventWrittenByScreeningCancellation() throws Exception {
        jdbc.update(
                """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES (?, 'unused-test-hash', 'ADMIN', now())
                """,
                ADMIN_LOGIN);
        long movie =
                jdbc.queryForObject(
                        """
                INSERT INTO movies(title, description, genre, duration_minutes, age_rating)
                VALUES ('Фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """,
                        Long.class);
        long hall =
                jdbc.queryForObject(
                        "INSERT INTO halls(name) VALUES ('Зал') RETURNING id", Long.class);
        long screening =
                jdbc.queryForObject(
                        """
                INSERT INTO screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                VALUES (?, ?, '2030-01-01 10:00:00+00', '2030-01-01 11:30:00+00', 300, 'SCHEDULED') RETURNING id
                """,
                        Long.class,
                        movie,
                        hall);

        mvc.perform(post("/admin/screenings/{id}/cancel", screening).with(admin()).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/admin/screenings/" + screening));
        var journal =
                mvc.perform(get(AUDIT).with(admin()))
                        .andExpect(status().isOk())
                        .andExpect(content().string(containsString("01.12.2029 10:15:30")))
                        .andExpect(content().string(containsString(">" + ADMIN_LOGIN + "</td>")))
                        .andExpect(content().string(containsString(">Сеанс отменён</td>")))
                        .andExpect(content().string(containsString(">SCREENING</td>")))
                        .andExpect(content().string(containsString(">" + screening + "</td>")))
                        .andExpect(content().string(not(containsString("cancelledBookings"))))
                        .andExpect(content().string(not(containsString("unused-test-hash"))));
        assertThat(events(journal))
                .containsExactly(
                        new AuditEventView(
                                NOW, ADMIN_LOGIN, "SCREENING_CANCELLED", "SCREENING", screening));
    }

    private ResultActions openJournal(int page) throws Exception {
        return mvc.perform(get(AUDIT).param("page", String.valueOf(page)).with(admin()))
                .andExpect(status().isOk());
    }

    @SuppressWarnings("unchecked")
    private Page<AuditEventView> events(ResultActions result) {
        return (Page<AuditEventView>) result.andReturn().getModelAndView().getModel().get("page");
    }

    private UserRequestPostProcessor admin() {
        return user(ADMIN_LOGIN).roles("ADMIN");
    }
}
