package ru.kinobroni.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.ReportRepository;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

@Service
public class ReportGenerationService {

    private static final Duration ABANDONED_AFTER = Duration.ofMinutes(5);

    private final ReportRepository reports;
    private final BookingItemRepository bookingItems;
    private final AuditEventRepository auditEvents;
    private final Clock clock;

    public ReportGenerationService(
            ReportRepository reports,
            BookingItemRepository bookingItems,
            AuditEventRepository auditEvents,
            Clock clock) {
        this.reports = reports;
        this.bookingItems = bookingItems;
        this.auditEvents = auditEvents;
        this.clock = clock;
    }

    @Transactional
    public Optional<Long> claimNext() {
        return reports.lockNextPending()
                .map(
                        report -> {
                            report.setStartedAt(clock.instant());
                            report.setStatus(ReportStatus.PROCESSING);
                            return report.getId();
                        });
    }

    @Transactional(timeout = 120)
    public void generate(long id) {
        // The row lock also prevents recovery from failing a report while CSV is being written.
        reports.lockProcessing(id).ifPresent(this::generate);
    }

    @Transactional
    public void fail(long id) {
        reports.failProcessing(id, clock.instant());
    }

    @Transactional
    public void failAbandoned() {
        Instant now = clock.instant();
        reports.failAbandoned(now.minus(ABANDONED_AFTER), now);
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
