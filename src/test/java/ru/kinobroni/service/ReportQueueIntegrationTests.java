package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootTest(properties = {"reports.worker.enabled=false", "reports.queue.capacity=2"})
@AutoConfigureMockMvc
@Import({PostgresTestConfiguration.class, ReportQueueIntegrationTests.QueryConfiguration.class})
@WithMockUser(username = "report-admin", roles = "ADMIN")
class ReportQueueIntegrationTests {

    private static final String API = "/api/admin/reports";
    private static final String ADMIN = "report-admin";
    private static final LocalDate FROM = LocalDate.parse("2030-01-01");
    private static final LocalDate TO = FROM.plusDays(365);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private ReportService reports;
    @Autowired private ReportGenerationService generation;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ReportStatements statements;
    @MockitoBean private Clock clock;
    @MockitoSpyBean private BookingItemRepository bookingItems;
    @MockitoSpyBean private AuditEventRepository auditEvents;

    @BeforeEach
    void prepareDatabase() {
        when(clock.instant()).thenReturn(Instant.parse("2000-01-01T00:00:00Z"));
        when(clock.withZone(ZoneOffset.UTC)).thenReturn(clock);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        jdbc.execute(
                "TRUNCATE reports, audit_events, users, movies, halls RESTART IDENTITY CASCADE");
        jdbc.update(
                """
                INSERT INTO users (login, password_hash, role, registered_at)
                VALUES (?, 'test-fixture', 'ADMIN', now())
                """,
                ADMIN);
    }

    @Test
    void acceptsBeforeCsvAndConcurrentWorkersDoNotGenerateTwice() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var queries = new AtomicInteger();
        var query = mockingDetails(bookingItems).getMockCreationSettings().getDefaultAnswer();
        doAnswer(
                        invocation -> {
                            queries.incrementAndGet();
                            started.countDown();
                            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                            return query.answer(invocation);
                        })
                .when(bookingItems)
                .findAllForReport(
                        Instant.parse("2030-01-01T00:00:00Z"),
                        Instant.parse("2031-01-02T00:00:00Z"));

        try (var threads = Executors.newFixedThreadPool(2)) {
            try {
                long id = accept();
                assertStatus("PENDING");
                assertDownloadConflict(id, "ещё в очереди");
                createBooking();

                var processing = threads.submit(new ReportQueueWorker(generation)::poll);
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertStatus("PROCESSING");
                assertDownloadConflict(id, "ещё формируется");
                assertThat(auditCount(id)).isZero();

                threads.submit(
                                () -> {
                                    new ReportQueueWorker(generation).poll();
                                    generation.generate(id);
                                })
                        .get(5, TimeUnit.SECONDS);
                assertThat(queries.get()).isEqualTo(1);

                release.countDown();
                processing.get(5, TimeUnit.SECONDS);

                assertStatus("READY");
                byte[] csv =
                        mvc.perform(get(API + "/{id}/download", id))
                                .andExpect(status().isOk())
                                .andExpect(
                                        header().string("Content-Type", "text/csv;charset=UTF-8"))
                                .andExpect(
                                        header().string(
                                                        "Content-Disposition",
                                                        containsString("attachment")))
                                .andReturn()
                                .getResponse()
                                .getContentAsByteArray();
                assertThat(csv).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
                assertThat(new String(csv, StandardCharsets.UTF_8).lines())
                        .hasSize(2)
                        .anySatisfy(
                                line ->
                                        assertThat(line)
                                                .startsWith(
                                                        "\"00000000-0000-0000-0000-000000000042\",\"ACTIVE\"")
                                                .endsWith("\"2030-01-02T10:00:00Z\",1,2,275.50"));
                assertThat(
                                jdbc.queryForObject(
                                        """
                        SELECT (details ->> 'rows')::int FROM audit_events
                        WHERE action = 'REPORT_GENERATED' AND entity_id = ?
                        """,
                                        Integer.class,
                                        id))
                        .isEqualTo(1);
                assertThat(auditCount(id)).isEqualTo(1);
                assertThat(
                                jdbc.queryForObject(
                                        """
                        SELECT u.login FROM audit_events a JOIN users u ON u.id = a.actor_id
                        WHERE a.action = 'REPORT_GENERATED' AND a.entity_id = ?
                        """,
                                        String.class,
                                        id))
                        .isEqualTo(ADMIN);
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void generationFailureRollsBackCsvAndSuccessAudit() throws Exception {
        long id = accept();
        var save = mockingDetails(auditEvents).getMockCreationSettings().getDefaultAnswer();
        doAnswer(
                        invocation -> {
                            save.answer(invocation);
                            throw new IllegalStateException("internal failure details");
                        })
                .when(auditEvents)
                .save(any());

        new ReportQueueWorker(generation).poll();

        assertFailed(id);
        assertStatus("FAILED");
        assertDownloadConflict(id, "Не удалось сформировать отчёт");
        mvc.perform(get("/admin/reports"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Не удалось сформировать")));
        mvc.perform(get("/admin/reports/{id}/download", id))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Content-Disposition"))
                .andExpect(content().string(containsString("Не удалось сформировать отчёт")));
    }

    @Test
    void workerCannotSeeUncommittedOrRolledBackRequest() throws Exception {
        try (var thread = Executors.newSingleThreadExecutor()) {
            transactions.executeWithoutResult(
                    transaction -> {
                        reports.enqueueBookingReport(ADMIN, FROM, TO);
                        try {
                            thread.submit(new ReportQueueWorker(generation)::poll)
                                    .get(5, TimeUnit.SECONDS);
                        } catch (Exception error) {
                            throw new AssertionError(error);
                        }
                        transaction.setRollbackOnly();
                    });
            thread.submit(new ReportQueueWorker(generation)::poll).get(5, TimeUnit.SECONDS);
        }
        verifyNoInteractions(bookingItems, auditEvents);
        assertThat(reports.listReports(ADMIN, 0, 20)).isEmpty();
    }

    @Test
    void restartFailsAbandonedProcessingAndResumesPending() {
        long abandoned = reports.enqueueBookingReport(ADMIN, FROM, TO).id();
        assertThat(generation.claimNext()).contains(abandoned);
        jdbc.update(
                "UPDATE reports SET started_at = now() - interval '6 minutes' WHERE id = ?",
                abandoned);
        long pending = reports.enqueueBookingReport(ADMIN, FROM, TO).id();

        new ReportQueueWorker(generation).poll();

        assertFailed(abandoned);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM reports WHERE id = ?", String.class, pending))
                .isEqualTo("READY");
        assertThat(auditCount(pending)).isEqualTo(1);
    }

    @Test
    void admissionIsSharedAndFullQueueDoesNotSaveAnotherReport() throws Exception {
        long processing = accept();
        assertThat(generation.claimNext()).contains(processing);
        var start = new CyclicBarrier(2);
        try (var threads = Executors.newFixedThreadPool(2)) {
            var first =
                    threads.submit(
                            () -> {
                                start.await(5, TimeUnit.SECONDS);
                                return tryEnqueue();
                            });
            var second =
                    threads.submit(
                            () -> {
                                start.await(5, TimeUnit.SECONDS);
                                return tryEnqueue();
                            });
            assertThat(
                            new boolean[] {
                                first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS)
                            })
                    .containsExactlyInAnyOrder(true, false);
        }
        mvc.perform(reportPost())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("Повторите запрос позже")));
        mvc.perform(
                        post("/admin/reports")
                                .with(csrf())
                                .param("from", FROM.toString())
                                .param("to", TO.toString()))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reports", Long.class)).isEqualTo(2);
        generation.generate(processing);
        accept();
    }

    @Test
    void statusLocationWorksOutsideFirstPageAndMetadataDoesNotSelectCsv() throws Exception {
        long older = accept();
        new ReportQueueWorker(generation).poll();
        long newer = accept();
        statements.metadataQueries.clear();

        mvc.perform(get(API).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newer));
        mvc.perform(get(statusLocation(older)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.requestedBy").value(ADMIN))
                .andExpect(jsonPath("$.completedAt").exists())
                .andExpect(
                        jsonPath("$.sizeBytes")
                                .value(
                                        jdbc.queryForObject(
                                                "SELECT octet_length(content) FROM reports WHERE id = ?",
                                                Integer.class,
                                                older)))
                .andExpect(jsonPath("$.downloadAvailable").value(true));
        assertThat(statements.metadataQueries)
                .hasSize(2)
                .allSatisfy(
                        sql ->
                                assertThat(
                                                sql.replace("octet_length(r.content)", "")
                                                        .replace("r.content is not null", ""))
                                        .doesNotContain("content", "select *"));
        mvc.perform(get(API + "/{id}", 999L)).andExpect(status().isNotFound());

        jdbc.update("UPDATE reports SET content = null WHERE id = ?", older);
        mvc.perform(get(statusLocation(older)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.downloadAvailable").value(false));
        mvc.perform(get("/admin/reports"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Файл недоступен")))
                .andExpect(
                        content()
                                .string(
                                        not(
                                                containsString(
                                                        "/admin/reports/" + older + "/download"))));
        assertDownloadConflict(older, "недоступен");
    }

    @Test
    void databaseClockKeepsFreshClaimDespiteJvmClockSkew() throws Exception {
        long id = accept();
        assertThat(generation.claimNext()).contains(id);
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT started_at BETWEEN now() - interval '1 minute' AND now()
                FROM reports WHERE id = ?
                """,
                                Boolean.class,
                                id))
                .isTrue();
        when(clock.instant()).thenReturn(Instant.parse("2099-01-01T00:00:00Z"));
        new ReportQueueWorker(generation).poll();
        assertStatus("PROCESSING");
        assertThat(auditCount(id)).isZero();
    }

    @Test
    void pollTimesOutOnDatabaseLockAndResumesAfterRelease() throws Exception {
        long id = accept();
        var locked = new CountDownLatch(1);
        var unlock = new CountDownLatch(1);
        try (var threads = Executors.newSingleThreadExecutor()) {
            var lock =
                    threads.submit(
                            () ->
                                    transactions.executeWithoutResult(
                                            tx -> {
                                                jdbc.execute(
                                                        "LOCK TABLE reports IN ACCESS EXCLUSIVE MODE");
                                                locked.countDown();
                                                try {
                                                    assertThat(unlock.await(10, TimeUnit.SECONDS))
                                                            .isTrue();
                                                } catch (InterruptedException error) {
                                                    Thread.currentThread().interrupt();
                                                    throw new AssertionError(error);
                                                }
                                            }));
            try {
                assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(generation::claimNext)
                        .rootCause()
                        .hasMessageContaining("canceling statement due to lock timeout");
                assertThatThrownBy(generation::failAbandoned)
                        .rootCause()
                        .hasMessageContaining("canceling statement due to lock timeout");
                new ReportQueueWorker(generation).poll();
            } finally {
                unlock.countDown();
            }
            lock.get(5, TimeUnit.SECONDS);
        }
        assertStatus("PENDING");
        new ReportQueueWorker(generation).poll();
        assertStatus("READY");
        assertThat(auditCount(id)).isEqualTo(1);
    }

    private boolean tryEnqueue() {
        try {
            reports.enqueueBookingReport(ADMIN, FROM, TO);
            return true;
        } catch (ReportQueueFullException expected) {
            return false;
        }
    }

    private long accept() throws Exception {
        var response =
                mvc.perform(reportPost())
                        .andExpect(status().isAccepted())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andExpect(jsonPath("$.sizeBytes").value(0))
                        .andExpect(jsonPath("$.downloadAvailable").value(false))
                        .andReturn()
                        .getResponse();
        long id = json.readTree(response.getContentAsString()).get("id").asLong();
        URI location = URI.create(response.getHeader("Location"));
        assertThat(location).isEqualTo(statusLocation(id));
        mvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("PENDING"));
        return id;
    }

    private URI statusLocation(long id) {
        return URI.create("http://localhost" + API + "/" + id);
    }

    private MockHttpServletRequestBuilder reportPost() {
        return post(API)
                .with(csrf().asHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                        """
                        {"from":"%s","to":"%s"}
                        """
                                .formatted(FROM, TO));
    }

    private void createBooking() {
        jdbc.update(
                """
                INSERT INTO users (login, password_hash, role, registered_at)
                VALUES ('report-viewer', 'test-fixture', 'USER', now())
                """);
        long hall =
                jdbc.queryForObject(
                        "INSERT INTO halls (name) VALUES ('Тестовый зал') RETURNING id",
                        Long.class);
        long movie =
                jdbc.queryForObject(
                        """
                INSERT INTO movies (title, description, genre, duration_minutes, age_rating)
                VALUES ('Тестовый фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """,
                        Long.class);
        long screening =
                jdbc.queryForObject(
                        """
                INSERT INTO screenings (movie_id, hall_id, starts_at, ends_at, price, status)
                VALUES (?, ?, '2030-01-02 10:00:00+00', '2030-01-02 11:30:00+00', 450, 'SCHEDULED') RETURNING id
                """,
                        Long.class,
                        movie,
                        hall);
        long seat =
                jdbc.queryForObject(
                        """
                INSERT INTO seats (hall_id, row_number, seat_number) VALUES (?, 1, 2) RETURNING id
                """,
                        Long.class,
                        hall);
        long place =
                jdbc.queryForObject(
                        """
                INSERT INTO screening_seats (screening_id, seat_id, hall_id) VALUES (?, ?, ?) RETURNING id
                """,
                        Long.class,
                        screening,
                        seat,
                        hall);
        long booking =
                jdbc.queryForObject(
                        """
                INSERT INTO bookings (user_id, screening_id, number, status, created_at, operation_id)
                SELECT id, ?, '00000000-0000-0000-0000-000000000042', 'ACTIVE',
                       '2030-01-01 09:00:00+00', '00000000-0000-0000-0000-000000000043'
                FROM users WHERE login = 'report-viewer' RETURNING id
                """,
                        Long.class,
                        screening);
        long item =
                jdbc.queryForObject(
                        """
                INSERT INTO booking_items (booking_id, screening_seat_id, screening_id, price)
                VALUES (?, ?, ?, 275.50) RETURNING id
                """,
                        Long.class,
                        booking,
                        place,
                        screening);
        jdbc.update(
                "UPDATE screening_seats SET current_booking_item_id = ? WHERE id = ?", item, place);
    }

    private void assertStatus(String state) throws Exception {
        mvc.perform(get(API))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value(state));
    }

    private void assertDownloadConflict(long id, String message) throws Exception {
        mvc.perform(get(API + "/{id}/download", id).accept("text/csv"))
                .andExpect(status().isConflict())
                .andExpect(header().doesNotExist("Content-Disposition"))
                .andExpect(jsonPath("$.message").value(containsString(message)));
    }

    private void assertFailed(long id) {
        assertThat(
                        jdbc.queryForObject(
                                """
                SELECT status = 'FAILED' AND content IS NULL AND completed_at IS NOT NULL
                FROM reports WHERE id = ?
                """,
                                Boolean.class,
                                id))
                .isTrue();
        assertThat(auditCount(id)).isZero();
    }

    private long auditCount(long id) {
        return jdbc.queryForObject(
                """
                SELECT count(*) FROM audit_events WHERE action = 'REPORT_GENERATED' AND entity_id = ?
                """,
                Long.class,
                id);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class QueryConfiguration {
        @Bean
        ReportStatements reportStatements() {
            return new ReportStatements();
        }

        @Bean
        HibernatePropertiesCustomizer reportQueryInspection(ReportStatements statements) {
            return properties -> properties.put(AvailableSettings.STATEMENT_INSPECTOR, statements);
        }
    }

    static class ReportStatements implements StatementInspector {
        private final Queue<String> metadataQueries = new ConcurrentLinkedQueue<>();

        @Override
        public String inspect(String sql) {
            if (sql.startsWith("select")
                    && sql.contains("from reports")
                    && !sql.contains("count(*)")) {
                metadataQueries.add(sql);
            }
            return sql;
        }
    }
}
