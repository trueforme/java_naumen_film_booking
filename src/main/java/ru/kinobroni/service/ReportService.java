package ru.kinobroni.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.ReportRepository.ReportMetadataRepository;
import ru.kinobroni.repository.UserRepository;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/** Ставит отчёты в очередь и предоставляет их состояние и готовые файлы. */
@Service
public class ReportService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_PERIOD_DAYS = 365;

    private final ReportRepository reports;
    private final UserRepository users;
    private final Clock clock;

    private final int queueCapacity;

    public ReportService(
            ReportRepository reports,
            UserRepository users,
            Clock clock,
            @Value("${reports.queue.capacity:100}") int queueCapacity) {
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("reports.queue.capacity must be positive");
        }
        this.queueCapacity = queueCapacity;
        this.reports = reports;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<ReportView> listReports(String actorLogin, int page, int size) {
        requireAdmin(actorLogin);
        validatePage(page, size);
        return reports.findMetadata(PageRequest.of(page, size)).map(this::toView);
    }

    @Transactional(readOnly = true)
    public ReportView getReport(String actorLogin, long reportId) {
        requireAdmin(actorLogin);
        return toView(metadata(reportId));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 5)
    public ReportView enqueueBookingReport(String actorLogin, LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        User actor = requireAdmin(actorLogin);
        reports.lockQueueAdmission();
        if (reports.countActive() >= queueCapacity) {
            throw new ReportQueueFullException();
        }

        Report report = new Report();
        report.setRequestedBy(actor);
        report.setParameters(
                Map.of("type", "bookings", "from", from.toString(), "to", to.toString()));
        report.setStatus(ReportStatus.PENDING);
        report.setCreatedAt(clock.instant());
        return new ReportView(
                reports.save(report).getId(),
                actor.getLogin(),
                from,
                to,
                ReportStatus.PENDING,
                report.getCreatedAt(),
                null,
                0,
                false);
    }

    @Transactional(readOnly = true)
    public ReportFile download(String actorLogin, long reportId) {
        requireAdmin(actorLogin);
        ReportMetadataRepository metadata = metadata(reportId);
        if (!metadata.getDownloadAvailable()) {
            throw new ReportNotReadyException(reportId, ReportStatus.valueOf(metadata.getStatus()));
        }
        Report report =
                reports.findDownloadableById(reportId)
                        .orElseThrow(
                                () -> new ReportNotReadyException(reportId, ReportStatus.READY));
        ReportPeriod period = ReportPeriod.read(report);
        return new ReportFile(
                "bookings-" + period.from() + "-" + period.to() + ".csv", report.getContent());
    }

    private User requireAdmin(String login) {
        if (login == null || login.isBlank()) {
            throw new AccessDeniedException("Не указан администратор");
        }
        return users.findByLogin(login)
                .filter(user -> user.getRole() == Role.ADMIN)
                .orElseThrow(
                        () -> new AccessDeniedException("Недостаточно прав для работы с отчётами"));
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new InputValidationException("Укажите начало и конец периода");
        }
        if (to.isBefore(from)) {
            throw new InputValidationException("Конец периода не может быть раньше начала");
        }
        if (ChronoUnit.DAYS.between(from, to) > MAX_PERIOD_DAYS) {
            throw new InputValidationException("Период отчёта не может превышать 366 дней");
        }
        if (to.equals(LocalDate.MAX)) {
            throw new InputValidationException("Недопустимая дата окончания периода");
        }
    }

    private void validatePage(int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InputValidationException(
                    "Размер страницы должен быть от 1 до " + MAX_PAGE_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
    }

    private ReportMetadataRepository metadata(long id) {
        return reports.findMetadataById(id).orElseThrow(() -> new ReportNotFoundException(id));
    }

    private ReportView toView(ReportMetadataRepository report) {
        return new ReportView(
                report.getId(),
                report.getRequestedBy(),
                LocalDate.parse(report.getPeriodFrom()),
                LocalDate.parse(report.getPeriodTo()),
                ReportStatus.valueOf(report.getStatus()),
                report.getCreatedAt(),
                report.getCompletedAt(),
                report.getSizeBytes(),
                report.getDownloadAvailable());
    }
}
