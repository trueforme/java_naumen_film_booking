package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.UserRepository;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

@Service
public class ReportService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_PERIOD_DAYS = 365;
    private static final byte[] UTF_8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final ReportRepository reports;
    private final BookingItemRepository bookingItems;
    private final UserRepository users;
    private final AuditEventRepository auditEvents;
    private final Clock clock;

    public ReportService(
            ReportRepository reports,
            BookingItemRepository bookingItems,
            UserRepository users,
            AuditEventRepository auditEvents,
            Clock clock) {
        this.reports = reports;
        this.bookingItems = bookingItems;
        this.users = users;
        this.auditEvents = auditEvents;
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
    public ReportView generateBookingReport(String actorLogin, LocalDate from, LocalDate to) {
        validatePeriod(from, to);
        User actor = requireAdmin(actorLogin);
        Instant fromInstant = from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant now = clock.instant();

        Report report = new Report();
        report.setRequestedBy(actor);
        report.setParameters(
                Map.of("type", "bookings", "from", from.toString(), "to", to.toString()));
        report.setStatus(ReportStatus.PROCESSING);
        report.setCreatedAt(now);
        reports.save(report);

        List<BookingItem> rows = bookingItems.findAllForReport(fromInstant, toExclusive);
        report.setContent(writeCsv(rows));
        report.setStatus(ReportStatus.READY);
        report.setCompletedAt(clock.instant());

        AuditEvent event = new AuditEvent();
        event.setActor(actor);
        event.setAction("REPORT_GENERATED");
        event.setEntityType("REPORT");
        event.setEntityId(report.getId());
        event.setCreatedAt(report.getCompletedAt());
        event.setDetails(
                Map.of(
                        "type", "bookings",
                        "from", from.toString(),
                        "to", to.toString(),
                        "rows", rows.size()));
        auditEvents.save(event);
        return toView(report);
    }

    @Transactional(readOnly = true)
    public ReportFile download(String actorLogin, long reportId) {
        requireAdmin(actorLogin);
        Report report =
                reports.findWithRequestedByById(reportId)
                        .orElseThrow(() -> new ReportNotFoundException(reportId));
        if (report.getStatus() != ReportStatus.READY || report.getContent() == null) {
            throw new ReportNotReadyException(reportId);
        }
        LocalDate from = parameterDate(report, "from");
        LocalDate to = parameterDate(report, "to");
        return new ReportFile("bookings-" + from + "-" + to + ".csv", report.getContent());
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

    private byte[] writeCsv(List<BookingItem> rows) {
        StringBuilder csv = new StringBuilder();
        appendText(csv, "Номер бронирования");
        appendText(csv, "Статус");
        appendText(csv, "Создано UTC");
        appendText(csv, "Отменено UTC");
        appendText(csv, "Причина отмены");
        appendText(csv, "Пользователь");
        appendText(csv, "Фильм");
        appendText(csv, "Зал");
        appendText(csv, "Начало сеанса UTC");
        appendText(csv, "Ряд");
        appendText(csv, "Место");
        appendLastText(csv, "Цена");

        for (BookingItem item : rows) {
            Booking booking = item.getBooking();
            Seat seat = item.getScreeningSeat().getSeat();
            appendText(csv, booking.getNumber().toString());
            appendText(csv, booking.getStatus().name());
            appendText(csv, booking.getCreatedAt().toString());
            appendText(
                    csv,
                    booking.getCancelledAt() == null ? "" : booking.getCancelledAt().toString());
            appendText(csv, booking.getCancellationReason());
            appendText(csv, booking.getUser().getLogin());
            appendText(csv, booking.getScreening().getMovie().getTitle());
            appendText(csv, booking.getScreening().getHall().getName());
            appendText(csv, booking.getScreening().getStartsAt().toString());
            appendNumber(csv, seat.getRowNumber());
            appendNumber(csv, seat.getSeatNumber());
            appendLastNumber(csv, item.getPrice());
        }

        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[UTF_8_BOM.length + body.length];
        System.arraycopy(UTF_8_BOM, 0, result, 0, UTF_8_BOM.length);
        System.arraycopy(body, 0, result, UTF_8_BOM.length, body.length);
        return result;
    }

    private void appendText(StringBuilder csv, String value) {
        appendEscaped(csv, value);
        csv.append(',');
    }

    private void appendLastText(StringBuilder csv, String value) {
        appendEscaped(csv, value);
        csv.append("\r\n");
    }

    private void appendNumber(StringBuilder csv, int value) {
        csv.append(value).append(',');
    }

    private void appendLastNumber(StringBuilder csv, BigDecimal value) {
        csv.append(value.toPlainString()).append("\r\n");
    }

    private void appendEscaped(StringBuilder csv, String value) {
        String safe = value == null ? "" : neutralizeFormula(value);
        csv.append('"').append(safe.replace("\"", "\"\"")).append('"');
    }

    private String neutralizeFormula(String value) {
        if (value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        return first == '='
                        || first == '+'
                        || first == '-'
                        || first == '@'
                        || first == '\t'
                        || first == '\r'
                        || first == '\n'
                ? "'" + value
                : value;
    }

    private ReportView toView(Report report) {
        return new ReportView(
                report.getId(),
                report.getRequestedBy().getLogin(),
                parameterDate(report, "from"),
                parameterDate(report, "to"),
                report.getStatus(),
                report.getCreatedAt(),
                report.getCompletedAt(),
                report.getContent() == null ? 0 : report.getContent().length);
    }

    private LocalDate parameterDate(Report report, String name) {
        Object value = report.getParameters().get(name);
        if (!(value instanceof String text)) {
            throw new IllegalStateException("Некорректные параметры сохранённого отчёта");
        }
        return LocalDate.parse(text);
    }
}
