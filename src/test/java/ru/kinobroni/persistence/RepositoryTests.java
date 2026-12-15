package ru.kinobroni.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.Notification;
import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.NotificationRepository;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.ReportRepository.ReportMetadataRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.UserRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class RepositoryTests extends DatabaseTestSupport {

    @Autowired private EntityManager entityManager;

    @Autowired private UserRepository users;

    @Autowired private ScreeningRepository screenings;

    @Autowired private ScreeningSeatRepository screeningSeats;

    @Autowired private BookingRepository bookings;

    @Autowired private BookingItemRepository items;

    @Autowired private NotificationRepository notifications;

    @Autowired private ReportRepository reports;

    @Autowired private AuditEventRepository auditEvents;

    @Test
    void preservesHistoryWhenSeatIsReleasedAndRebooked() {
        ScreeningSeat screeningSeat = screeningSeats.findById(screeningSeatId).orElseThrow();
        Booking first = saveBooking();
        BookingItem firstItem = saveItem(first, screeningSeat);
        screeningSeat.setCurrentBookingItem(firstItem);
        screeningSeats.saveAndFlush(screeningSeat);

        screeningSeat.setCurrentBookingItem(null);
        first.setStatus(BookingStatus.CANCELLED);
        first.setCancelledAt(Instant.parse("2029-12-01T11:00:00Z"));
        first.setCancellationReason("Отмена пользователем");
        entityManager.flush();

        Booking second = saveBooking();
        BookingItem secondItem = saveItem(second, screeningSeat);
        screeningSeat.setCurrentBookingItem(secondItem);
        screeningSeats.saveAndFlush(screeningSeat);
        entityManager.clear();

        ScreeningSeat loaded = screeningSeats.findById(screeningSeatId).orElseThrow();
        assertThat(loaded.getCurrentBookingItem().getId()).isEqualTo(secondItem.getId());
        assertThat(items.findById(firstItem.getId()).orElseThrow().getPrice())
                .isEqualByComparingTo("300.00");
        assertThat(bookings.findById(first.getId()).orElseThrow().getStatus())
                .isEqualTo(BookingStatus.CANCELLED);
    }

    @Test
    void preservesSnapshotValuesWhenMovieAndScreeningChange() {
        ScreeningSeat screeningSeat = screeningSeats.findById(screeningSeatId).orElseThrow();
        BookingItem item = saveItem(saveBooking(), screeningSeat);
        Screening screening = screeningSeat.getScreening();
        Instant originalEnd = screening.getEndsAt();

        screening.setPrice(new BigDecimal("500.00"));
        screening.getMovie().setDurationMinutes(120);
        entityManager.flush();
        entityManager.clear();

        Screening loaded = screenings.findById(screeningId).orElseThrow();
        assertThat(loaded.getPrice()).isEqualByComparingTo("500.00");
        assertThat(loaded.getMovie().getDurationMinutes()).isEqualTo(120);
        assertThat(loaded.getEndsAt()).isEqualTo(originalEnd);
        assertThat(items.findById(item.getId()).orElseThrow().getPrice())
                .isEqualByComparingTo("300.00");
    }

    @Test
    void loadsBookingItemsForCsvReportPeriodWithRequiredRelations() {
        ScreeningSeat screeningSeat = screeningSeats.findById(screeningSeatId).orElseThrow();
        saveItem(saveBooking(), screeningSeat);
        entityManager.clear();

        List<BookingItem> rows =
                items.findAllForReport(
                        Instant.parse("2029-12-01T00:00:00Z"),
                        Instant.parse("2029-12-02T00:00:00Z"));

        assertThat(rows)
                .singleElement()
                .satisfies(
                        item -> {
                            assertThat(item.getBooking().getUser().getLogin()).isEqualTo("viewer");
                            assertThat(item.getBooking().getScreening().getMovie().getTitle())
                                    .isEqualTo("Фильм");
                            assertThat(item.getScreeningSeat().getSeat().getRowNumber())
                                    .isEqualTo(1);
                            assertThat(item.getPrice()).isEqualByComparingTo("300.00");
                        });
        assertThat(
                        items.findAllForReport(
                                Instant.parse("2029-12-02T00:00:00Z"),
                                Instant.parse("2029-12-03T00:00:00Z")))
                .isEmpty();
    }

    @Test
    void preservesReportParametersAndCsv() {
        byte[] csv = "number,price\n1,300.00\n".getBytes(StandardCharsets.UTF_8);
        Report report = new Report();
        report.setRequestedBy(users.findById(userId).orElseThrow());
        report.setParameters(Map.of("format", "csv"));
        report.setStatus(ReportStatus.READY);
        report.setCreatedAt(Instant.parse("2029-12-01T10:00:00Z"));
        report.setCompletedAt(Instant.parse("2029-12-01T10:01:00Z"));
        report.setContent(csv);
        reports.saveAndFlush(report);
        entityManager.clear();

        Report loaded = reports.findDownloadableById(report.getId()).orElseThrow();
        assertThat(loaded.getParameters()).containsEntry("format", "csv");
        assertThat(loaded.getContent()).containsExactly(csv);
        assertThat(loaded.getCreatedAt()).isEqualTo(report.getCreatedAt());
        assertThat(loaded.getRequestedBy().getId()).isEqualTo(userId);
        assertThat(reports.findMetadata(PageRequest.of(0, 20)))
                .extracting(ReportMetadataRepository::getId)
                .containsExactly(report.getId());
    }

    @Test
    void preservesSystemAuditEventWithoutActor() {
        AuditEvent event = new AuditEvent();
        event.setAction("SCREENING_CREATED");
        event.setEntityType("SCREENING");
        event.setEntityId(screeningId);
        event.setCreatedAt(Instant.parse("2029-12-01T10:00:00Z"));
        event.setDetails(Map.of("source", "system"));
        auditEvents.saveAndFlush(event);
        entityManager.clear();

        AuditEvent loaded = auditEvents.findById(event.getId()).orElseThrow();
        assertThat(loaded.getActor()).isNull();
        assertThat(loaded.getEntityId()).isEqualTo(screeningId);
        assertThat(loaded.getDetails()).containsEntry("source", "system");
    }

    @Test
    void preservesUnreadNotification() {
        Notification notification = new Notification();
        notification.setUser(users.findById(userId).orElseThrow());
        notification.setMessage("Бронирование создано");
        notification.setCreatedAt(Instant.parse("2029-12-01T10:00:00Z"));
        notifications.saveAndFlush(notification);
        entityManager.clear();

        Notification loaded = notifications.findById(notification.getId()).orElseThrow();
        assertThat(loaded.getUser().getId()).isEqualTo(userId);
        assertThat(loaded.getMessage()).isEqualTo(notification.getMessage());
        assertThat(loaded.getReadAt()).isNull();
    }

    @Test
    void queriesAndMarksNotificationsOnlyForRequestedUser() {
        Notification own = new Notification();
        own.setUser(users.findById(userId).orElseThrow());
        own.setMessage("Свой сеанс отменён");
        own.setCreatedAt(Instant.parse("2029-12-01T10:00:00Z"));
        notifications.saveAndFlush(own);

        long otherUserId =
                insertReturningId(
                        """
                        INSERT INTO users(login, password_hash, role, registered_at)
                        VALUES ('other', 'hash', 'USER', now()) RETURNING id
                        """);
        Notification foreign = new Notification();
        foreign.setUser(users.findById(otherUserId).orElseThrow());
        foreign.setMessage("Чужой сеанс отменён");
        foreign.setCreatedAt(Instant.parse("2029-12-01T11:00:00Z"));
        notifications.saveAndFlush(foreign);

        assertThat(notifications.findAllByUser_Login("viewer", PageRequest.of(0, 20)))
                .extracting(Notification::getMessage)
                .containsExactly("Свой сеанс отменён");
        assertThat(notifications.countByUser_LoginAndReadAtIsNull("viewer")).isOne();
        assertThat(notifications.findByIdAndUser_Login(own.getId(), "viewer")).isPresent();
        assertThat(notifications.findByIdAndUser_Login(foreign.getId(), "viewer")).isEmpty();

        Instant readAt = Instant.parse("2029-12-01T12:00:00Z");
        assertThat(notifications.markAllRead("viewer", readAt)).isOne();
        entityManager.clear();

        assertThat(notifications.findById(own.getId()).orElseThrow().getReadAt()).isEqualTo(readAt);
        assertThat(notifications.findById(foreign.getId()).orElseThrow().getReadAt()).isNull();
    }

    private Booking saveBooking() {
        Booking booking = new Booking();
        booking.setUser(users.findById(userId).orElseThrow());
        booking.setScreening(screenings.findById(screeningId).orElseThrow());
        booking.setNumber(UUID.randomUUID());
        booking.setOperationId(UUID.randomUUID());
        booking.setStatus(BookingStatus.ACTIVE);
        booking.setCreatedAt(Instant.parse("2029-12-01T10:00:00Z"));
        return bookings.saveAndFlush(booking);
    }

    private BookingItem saveItem(Booking booking, ScreeningSeat screeningSeat) {
        BookingItem item = new BookingItem();
        item.setBooking(booking);
        item.setScreeningSeat(screeningSeat);
        item.setScreening(screeningSeat.getScreening());
        item.setPrice(new BigDecimal("300.00"));
        return items.saveAndFlush(item);
    }
}
