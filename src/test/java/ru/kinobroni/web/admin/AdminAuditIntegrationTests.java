package ru.kinobroni.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.AdminAuditService.JournalPage;
import ru.kinobroni.service.AdminScreeningService;
import ru.kinobroni.service.dto.AuditEventView;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.LongStream;

@SpringBootTest(properties = "spring.jpa.open-in-view=false")
@Import({PostgresTestConfiguration.class, AdminAuditIntegrationTests.QueryConfiguration.class})
@AutoConfigureMockMvc
class AdminAuditIntegrationTests {

    private static final String AUDIT = "/admin/audit";
    private static final String ADMIN_LOGIN = "audit-admin";
    private static final Instant NOW = Instant.parse("2029-12-01T10:15:30Z");
    private static final Instant START = Instant.parse("2030-01-01T10:00:00Z");
    private static final String BOUNDARY_TIME = "2029-12-01T10:15:30.123456Z";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private AdminScreeningService screenings;
    @Autowired private TransactionTemplate transactions;
    @Autowired private AuditStatements statements;
    @MockitoBean private Clock clock;

    @BeforeEach
    void prepareDatabase() {
        given(clock.instant()).willReturn(NOW);
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
    }

    @Test
    void onlyAdminCanOpenJournalAndActiveLinkIsAnnounced() throws Exception {
        mvc.perform(get(AUDIT))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(get(AUDIT).with(user("viewer").roles("USER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin").with(admin()))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "<a class=\"nav-link\" href=\"/admin/audit\">Журнал действий")));
        openJournal(get(AUDIT))
                .andExpect(
                        content()
                                .string(
                                        matchesPattern(
                                                "(?s).*<a(?=[^>]+aria-current=\"page\")(?=[^>]+href=\"/admin/audit\")[^>]*>Журнал действий</a>.*")))
                .andExpect(content().string(containsString("Действий пока нет")));
    }

    @Test
    void cursorKeepsMicrosecondsAndIdTieBreakerWhenNewRowsArrive() throws Exception {
        jdbc.update(
                """
                INSERT INTO audit_events(action, entity_type, entity_id, created_at, details)
                SELECT 'EXTERNAL', 'UNKNOWN', 100 + n, '2029-12-01 13:15:30.123456+03', '{"internal":"hidden-audit-details"}'
                FROM generate_series(1, 21) AS series(n) ORDER BY n
                """);
        jdbc.update(
                """
                INSERT INTO audit_events(action, entity_type, entity_id, created_at, details)
                VALUES ('<external>', 'UNKNOWN', 22, '2029-12-01 10:15:30.123455+00', '{}'),
                       ('SYSTEM', 'UNKNOWN', NULL, '2029-12-01 09:00:00+00', '{}')
                """);

        statements.queries.clear();
        var first =
                openJournal(get(AUDIT))
                        .andExpect(content().string(containsString("01.12.2029 10:15:30.123456")))
                        .andExpect(content().string(not(containsString("hidden-audit-details"))));
        assertThat(journal(first).rows())
                .extracting(AuditEventView::id)
                .containsExactlyElementsOf(
                        LongStream.iterate(21, id -> id - 1).limit(20).boxed().toList());
        var next = journal(first).next();
        assertThat(next.createdAt()).isEqualTo(Instant.parse(BOUNDARY_TIME));
        assertThat(next.id()).isEqualTo(2);
        var nextLink =
                Pattern.compile("href=\"(/admin/audit\\?[^\"]+)\">Более старые</a>")
                        .matcher(first.andReturn().getResponse().getContentAsString());
        assertThat(nextLink.find()).isTrue();

        jdbc.update(
                """
                INSERT INTO audit_events(action, entity_type, created_at, details)
                VALUES ('NEWER', 'UNKNOWN', '2029-12-02 10:00:00+00', '{}'),
                       ('TIED', 'UNKNOWN', '2029-12-01 10:15:30.123456+00', '{}')
                """);
        var second =
                openJournal(get(URI.create(nextLink.group(1).replace("&amp;", "&"))))
                        .andExpect(
                                content()
                                        .string(
                                                containsString(
                                                        "href=\"/admin/audit\">К началу журнала")))
                        .andExpect(content().string(not(containsString("Более старые</a>"))))
                        .andExpect(content().string(containsString("&lt;external&gt;")))
                        .andExpect(content().string(not(containsString("<external>"))))
                        .andExpect(content().string(containsString(">Система</td>")))
                        .andExpect(content().string(containsString(">—</td>")));
        assertThat(journal(second).rows())
                .extracting(AuditEventView::entityId)
                .containsExactly(101L, 22L, null);
        assertThat(statements.queries)
                .hasSize(2)
                .allSatisfy(
                        sql ->
                                assertThat(sql)
                                        .contains("fetch first")
                                        .doesNotContain(
                                                "count(", "offset", "details", "password_hash"));
        openJournal(get(AUDIT).param("beforeTime", "2029-12-01T09:00:00Z").param("beforeId", "23"))
                .andExpect(content().string(containsString("Более старых действий нет.")));
    }

    @Test
    void rejectsLegacyPageIncludingEncodedWhitespace() throws Exception {
        for (String query : List.of("page=0", "page=", "page=1%202")) {
            mvc.perform(get(URI.create(AUDIT + "?" + query)).with(admin()))
                    .andExpect(status().isBadRequest());
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"1 2", "0", "-1", "+1", "9223372036854775808"})
    void rejectsInvalidCursorId(String id) throws Exception {
        var request = get(AUDIT).param("beforeTime", BOUNDARY_TIME);
        if (id != null) {
            request.param("beforeId", id);
        }
        mvc.perform(request.with(admin())).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
            strings = {
                " 2029-12-01T10:15:30Z",
                "2029-02-29T10:15:30Z",
                "2029-12-01T24:00:00Z",
                "2029-12-01T10:15:60Z",
                "2029-12-01T10:15:30.1234567Z",
                "+1000000000-01-01T00:00:00Z"
            })
    void rejectsInvalidCursorTime(String time) throws Exception {
        var request = get(AUDIT).param("beforeId", "1");
        if (time != null) {
            request.param("beforeTime", time);
        }
        mvc.perform(request.with(admin())).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsRepeatedCursorParameters() throws Exception {
        mvc.perform(
                        get(AUDIT)
                                .param("beforeTime", BOUNDARY_TIME, BOUNDARY_TIME)
                                .param("beforeId", "1")
                                .with(admin()))
                .andExpect(status().isBadRequest());
        mvc.perform(
                        get(AUDIT)
                                .param("beforeTime", BOUNDARY_TIME)
                                .param("beforeId", "1", "2")
                                .with(admin()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void showsTheEventWrittenByScreeningCancellation() throws Exception {
        var show = createScreening();
        mvc.perform(post("/admin/screenings/{id}/cancel", show.id()).with(admin()).with(csrf()))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/admin/screenings/" + show.id()));
        assertJournal("Сеанс отменён", "SCREENING_CANCELLED", show.id())
                .andExpect(content().string(not(containsString("cancelledBookings"))));
    }

    @Test
    void auditsRescheduleThroughFormAndPriceChangeThroughApi() throws Exception {
        var show = createScreening();
        mvc.perform(
                        post("/admin/screenings/{id}", show.id())
                                .with(admin())
                                .with(csrf())
                                .param("hallId", String.valueOf(show.hallId()))
                                .param("startsAt", "2030-01-01T12:00:00")
                                .param("price", "300")
                                .param("expectedVersion", "0")
                                .param("actorLogin", "not-the-actor"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/admin/screenings/" + show.id()));
        assertThat(screenings.get(show.id()).startsAt()).isEqualTo(START.plusSeconds(7200));
        assertJournal("Сеанс изменён", "SCREENING_UPDATED", show.id());
        Instant updatedAt = NOW.plusSeconds(1);
        given(clock.instant()).willReturn(updatedAt);
        mvc.perform(editApi(show, START.plusSeconds(7200), "450", 1).with(csrf()))
                .andExpect(status().isOk());
        assertThat(screenings.get(show.id()).price()).isEqualByComparingTo("450");
        assertThat(journal(openJournal(get(AUDIT))).rows())
                .containsExactly(
                        new AuditEventView(
                                2,
                                updatedAt,
                                ADMIN_LOGIN,
                                "SCREENING_UPDATED",
                                "SCREENING",
                                show.id()),
                        new AuditEventView(
                                1, NOW, ADMIN_LOGIN, "SCREENING_UPDATED", "SCREENING", show.id()));
        assertThat(jdbc.queryForList("SELECT details::text FROM audit_events", String.class))
                .containsOnly("{}");
    }

    @Test
    void noOpAndRejectedEditsDoNotLeaveEvents() throws Exception {
        var show = createScreening();
        var original = screenings.get(show.id());
        mvc.perform(editApi(show, START, "300.000", 0).with(csrf())).andExpect(status().isOk());
        mvc.perform(editApi(show, START, "450", 1).with(csrf())).andExpect(status().isConflict());
        mvc.perform(editApi(show, START, "-1", 0).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(editApi(show, START, "450", 0)).andExpect(status().isForbidden());
        assertThat(screenings.get(show.id())).isEqualTo(original);
        assertThat(journal(openJournal(get(AUDIT))).rows()).isEmpty();
    }

    @Test
    void rollsBackAuditTogetherWithAnAppliedEdit() throws Exception {
        var show = createScreening();
        var original = screenings.get(show.id());
        transactions.executeWithoutResult(
                tx -> {
                    screenings.update(
                            show.id(),
                            show.hallId(),
                            START,
                            new BigDecimal("450"),
                            0L,
                            ADMIN_LOGIN);
                    assertThat(screenings.get(show.id()).price()).isEqualByComparingTo("450");
                    assertThat(jdbc.queryForList("SELECT action FROM audit_events", String.class))
                            .containsExactly("SCREENING_UPDATED");
                    tx.setRollbackOnly();
                });
        assertThat(screenings.get(show.id())).isEqualTo(original);
        assertThat(journal(openJournal(get(AUDIT))).rows()).isEmpty();
    }

    private ResultActions assertJournal(String label, String action, long screening)
            throws Exception {
        var result =
                openJournal(get(AUDIT))
                        .andExpect(content().string(containsString("01.12.2029 10:15:30")))
                        .andExpect(content().string(containsString(">" + ADMIN_LOGIN + "</td>")))
                        .andExpect(content().string(containsString(">" + label + "</span>")))
                        .andExpect(content().string(containsString(">SCREENING</td>")))
                        .andExpect(content().string(containsString(">" + screening + "</td>")))
                        .andExpect(content().string(not(containsString("unused-test-hash"))));
        assertThat(journal(result).rows())
                .containsExactly(
                        new AuditEventView(1, NOW, ADMIN_LOGIN, action, "SCREENING", screening));
        return result;
    }

    private Show createScreening() {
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
        return new Show(screening, hall);
    }

    private MockHttpServletRequestBuilder editApi(
            Show show, Instant start, String price, long version) {
        return put("/api/admin/screenings/{id}", show.id())
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        """
                        {"hallId":%d,"startsAt":"%s","price":%s,"expectedVersion":%d}
                        """
                                .formatted(show.hallId(), start, price, version));
    }

    private ResultActions openJournal(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(admin())).andExpect(status().isOk());
    }

    private JournalPage journal(ResultActions result) {
        return (JournalPage) result.andReturn().getModelAndView().getModel().get("journal");
    }

    private UserRequestPostProcessor admin() {
        return user(ADMIN_LOGIN).roles("ADMIN");
    }

    private record Show(long id, long hallId) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class QueryConfiguration {
        @Bean
        AuditStatements auditStatements() {
            return new AuditStatements();
        }

        @Bean
        HibernatePropertiesCustomizer auditQueryInspection(AuditStatements inspector) {
            return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, inspector);
        }
    }

    static class AuditStatements implements StatementInspector {
        private final List<String> queries = new ArrayList<>();

        @Override
        public String inspect(String sql) {
            if (sql.startsWith("select") && sql.contains("from audit_events")) {
                queries.add(sql);
            }
            return sql;
        }
    }
}
