package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.UserRepository;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

class ReportServiceTests {

    private static final Instant NOW = Instant.parse("2030-02-01T10:00:00Z");

    private final ReportRepository reports = mock(ReportRepository.class);
    private final BookingItemRepository bookingItems = mock(BookingItemRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AuditEventRepository auditEvents = mock(AuditEventRepository.class);
    private final ReportService service =
            new ReportService(
                    reports, bookingItems, users, auditEvents, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void generatesStoredUtf8CsvAndAuditEvent() {
        User admin = user("admin", Role.ADMIN);
        when(users.findByLogin("admin")).thenReturn(Optional.of(admin));
        when(reports.save(any(Report.class)))
                .thenAnswer(
                        invocation -> {
                            Report report = invocation.getArgument(0);
                            ReflectionTestUtils.setField(report, "id", 17L);
                            return report;
                        });
        when(bookingItems.findAllForReport(
                        Instant.parse("2030-01-01T00:00:00Z"),
                        Instant.parse("2030-02-01T00:00:00Z")))
                .thenReturn(List.of(bookingItem()));

        var result =
                service.generateBookingReport(
                        "admin", LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-31"));

        assertThat(result.id()).isEqualTo(17);
        assertThat(result.status()).isEqualTo(ReportStatus.READY);
        ArgumentCaptor<Report> reportCaptor = ArgumentCaptor.forClass(Report.class);
        verify(reports).save(reportCaptor.capture());
        byte[] content = reportCaptor.getValue().getContent();
        assertThat(content).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        String csv = new String(content, 3, content.length - 3, StandardCharsets.UTF_8);
        assertThat(csv)
                .contains("\"Номер бронирования\",\"Статус\"")
                .contains("\"'=Фильм, опасный\"")
                .contains("1,2,300.00\r\n");

        ArgumentCaptor<AuditEvent> auditCaptor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditEvents).save(auditCaptor.capture());
        assertThat(auditCaptor.getValue().getAction()).isEqualTo("REPORT_GENERATED");
        assertThat(auditCaptor.getValue().getEntityId()).isEqualTo(17);
        assertThat(auditCaptor.getValue().getDetails()).containsEntry("rows", 1);
    }

    @Test
    void createsHeaderOnlyCsvForEmptyPeriod() {
        User admin = user("admin", Role.ADMIN);
        when(users.findByLogin("admin")).thenReturn(Optional.of(admin));
        when(reports.save(any(Report.class)))
                .thenAnswer(
                        invocation -> {
                            Report report = invocation.getArgument(0);
                            ReflectionTestUtils.setField(report, "id", 18L);
                            return report;
                        });
        when(bookingItems.findAllForReport(any(), any())).thenReturn(List.of());

        var result =
                service.generateBookingReport(
                        "admin", LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-01"));

        assertThat(result.sizeBytes()).isGreaterThan(3);
    }

    @Test
    void rejectsInvalidPeriodBeforeReadingDatabase() {
        assertThatThrownBy(
                        () ->
                                service.generateBookingReport(
                                        "admin",
                                        LocalDate.parse("2030-02-01"),
                                        LocalDate.parse("2030-01-01")))
                .isInstanceOf(InputValidationException.class);
        verifyNoInteractions(reports, bookingItems, users, auditEvents);
    }

    @Test
    void enforcesAdminRoleInsideService() {
        when(users.findByLogin("viewer")).thenReturn(Optional.of(user("viewer", Role.USER)));

        assertThatThrownBy(
                        () ->
                                service.generateBookingReport(
                                        "viewer",
                                        LocalDate.parse("2030-01-01"),
                                        LocalDate.parse("2030-01-31")))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(reports, bookingItems, auditEvents);
    }

    @Test
    void downloadsOnlyReadyReportWithDefensiveCopy() {
        when(users.findByLogin("admin")).thenReturn(Optional.of(user("admin", Role.ADMIN)));
        Report report = new Report();
        report.setRequestedBy(user("admin", Role.ADMIN));
        report.setParameters(
                java.util.Map.of("type", "bookings", "from", "2030-01-01", "to", "2030-01-31"));
        report.setStatus(ReportStatus.READY);
        report.setContent(new byte[] {1, 2, 3});
        when(reports.findWithRequestedByById(17)).thenReturn(Optional.of(report));

        var file = service.download("admin", 17);
        byte[] firstRead = file.content();
        firstRead[0] = 9;

        assertThat(file.filename()).isEqualTo("bookings-2030-01-01-2030-01-31.csv");
        assertThat(file.content()).containsExactly(1, 2, 3);
    }

    private BookingItem bookingItem() {
        User viewer = user("viewer", Role.USER);
        Movie movie = new Movie();
        movie.setTitle("=Фильм, опасный");
        Hall hall = new Hall();
        hall.setName("Первый зал");
        Screening screening = new Screening();
        screening.setMovie(movie);
        screening.setHall(hall);
        screening.setStartsAt(Instant.parse("2030-02-10T10:00:00Z"));
        Seat seat = new Seat();
        seat.setRowNumber(1);
        seat.setSeatNumber(2);
        ScreeningSeat screeningSeat = new ScreeningSeat();
        screeningSeat.setSeat(seat);
        Booking booking = new Booking();
        booking.setUser(viewer);
        booking.setScreening(screening);
        booking.setNumber(UUID.fromString("00000000-0000-0000-0000-000000000007"));
        booking.setStatus(BookingStatus.ACTIVE);
        booking.setCreatedAt(Instant.parse("2030-01-15T10:00:00Z"));
        BookingItem item = new BookingItem();
        item.setBooking(booking);
        item.setScreeningSeat(screeningSeat);
        item.setPrice(new BigDecimal("300.00"));
        return item;
    }

    private User user(String login, Role role) {
        User user = new User();
        user.setLogin(login);
        user.setRole(role);
        return user;
    }
}
