package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.UserRepository;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

@Service
public class ReportService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_PERIOD_DAYS = 365;

    private final ReportRepository reports;
    private final UserRepository users;
    private final Clock clock;

    public ReportService(ReportRepository reports, UserRepository users, Clock clock) {
        this.reports = reports;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<ReportView> listReports(String actorLogin, int page, int size) {
        requireAdmin(actorLogin);
        validatePage(page, size);
        return reports.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(page, size))
                .map(this::toView);
    }

    @Transactional
    public ReportView enqueueBookingReport(String actorLogin, LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        User actor = requireAdmin(actorLogin);

        Report report = new Report();
        report.setRequestedBy(actor);
        report.setParameters(
                Map.of("type", "bookings", "from", from.toString(), "to", to.toString()));
        report.setStatus(ReportStatus.PENDING);
        report.setCreatedAt(clock.instant());
        return toView(reports.save(report));
    }

    @Transactional(readOnly = true)
    public ReportFile download(String actorLogin, long reportId) {
        requireAdmin(actorLogin);
        Report report =
                reports.findWithRequestedByById(reportId)
                        .orElseThrow(() -> new ReportNotFoundException(reportId));
        if (report.getStatus() != ReportStatus.READY || report.getContent() == null) {
            throw new ReportNotReadyException(reportId, report.getStatus());
        }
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

    private ReportView toView(Report report) {
        ReportPeriod period = ReportPeriod.read(report);
        return new ReportView(
                report.getId(),
                report.getRequestedBy().getLogin(),
                period.from(),
                period.to(),
                report.getStatus(),
                report.getCreatedAt(),
                report.getCompletedAt(),
                report.getContent() == null ? 0 : report.getContent().length);
    }
}
