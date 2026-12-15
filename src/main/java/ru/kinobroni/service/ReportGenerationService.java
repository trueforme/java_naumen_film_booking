package ru.kinobroni.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.ReportRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

/** Забирает задания из очереди и сохраняет сформированные CSV-отчёты. */
@Service
public class ReportGenerationService {

    private final ReportRepository reports;
    private final BookingItemRepository bookingItems;
    private final AuditEventRepository auditEvents;
    private final Clock clock;
    private final JdbcTemplate jdbc;

    public ReportGenerationService(
            ReportRepository reports,
            BookingItemRepository bookingItems,
            AuditEventRepository auditEvents,
            Clock clock,
            JdbcTemplate jdbc) {
        this.reports = reports;
        this.bookingItems = bookingItems;
        this.auditEvents = auditEvents;
        this.clock = clock;
        this.jdbc = jdbc;
    }

    @Transactional(timeout = 3)
    public Optional<Long> claimNext() {
        limitPollingWait();
        return reports.claimNext();
    }

    @Transactional(timeout = 120)
    public void generate(long id) {
        // The row lock also prevents recovery from failing a report while CSV is being written.
        jdbc.execute("SET LOCAL lock_timeout = '500ms'");
        reports.lockProcessing(id).ifPresent(this::generate);
    }

    @Transactional(timeout = 3)
    public void fail(long id) {
        limitPollingWait();
        reports.failProcessing(id, clock.instant());
    }

    @Transactional(timeout = 3)
    public void failAbandoned() {
        limitPollingWait();
        reports.failAbandoned();
    }

    private void limitPollingWait() {
        jdbc.execute("SET LOCAL lock_timeout = '500ms'");
        jdbc.execute("SET LOCAL statement_timeout = '2s'");
    }

    private void generate(Report report) {
        ReportPeriod period = ReportPeriod.read(report);
        Instant from = period.from().atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = period.to().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        var rows = bookingItems.findAllForReport(from, toExclusive);

        report.setContent(ReportCsvWriter.writeCsv(rows));
        report.setStatus(ReportStatus.READY);
        report.setCompletedAt(clock.instant());

        AuditEvent event = new AuditEvent();
        event.setActor(report.getRequestedBy());
        event.setAction("REPORT_GENERATED");
        event.setEntityType("REPORT");
        event.setEntityId(report.getId());
        event.setCreatedAt(report.getCompletedAt());
        event.setDetails(
                Map.of(
                        "type",
                        "bookings",
                        "from",
                        period.from().toString(),
                        "to",
                        period.to().toString(),
                        "rows",
                        rows.size()));
        auditEvents.save(event);
    }
}
