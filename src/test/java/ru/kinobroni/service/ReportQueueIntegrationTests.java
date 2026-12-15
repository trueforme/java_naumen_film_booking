package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@SpringBootTest(properties = "reports.worker.enabled=false")
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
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
    @MockitoSpyBean private BookingItemRepository bookingItems;
    @MockitoSpyBean private AuditEventRepository auditEvents;

    @BeforeEach
    void prepareDatabase() {
        jdbc.execute("TRUNCATE reports, audit_events, users RESTART IDENTITY CASCADE");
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
                assertThat(new String(csv, StandardCharsets.UTF_8)).contains("Номер бронирования");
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

    private long accept() throws Exception {
        String body =
                mvc.perform(
                                post(API)
                                        .with(csrf().asHeader())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                {"from":"%s","to":"%s"}
                                """
                                                        .formatted(FROM, TO)))
                        .andExpect(status().isAccepted())
                        .andExpect(header().doesNotExist("Location"))
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andExpect(jsonPath("$.sizeBytes").value(0))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return json.readTree(body).get("id").asLong();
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
}
