package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import ru.kinobroni.domain.Report;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.ReportRepository;
import ru.kinobroni.repository.ReportRepository.ReportMetadataRepository;
import ru.kinobroni.repository.UserRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

class ReportServiceTests {

    private static final LocalDate FROM = LocalDate.parse("2030-01-01");
    private static final LocalDate TO = LocalDate.parse("2030-01-31");

    private final ReportRepository reports = mock(ReportRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final ReportService service = new ReportService(reports, users, Clock.systemUTC(), 100);

    @Test
    void rejectsInvalidPeriodBeforeReadingDatabase() {
        assertThatThrownBy(() -> service.enqueueBookingReport("admin", TO, FROM))
                .isInstanceOf(InputValidationException.class);
        assertThatThrownBy(() -> service.enqueueBookingReport("admin", FROM, FROM.plusDays(366)))
                .isInstanceOf(InputValidationException.class);
        verifyNoInteractions(reports, users);
    }

    @Test
    void enforcesAdminRoleInsideService() {
        when(users.findByLogin("viewer")).thenReturn(Optional.of(user("viewer", Role.USER)));
        assertThatThrownBy(() -> service.enqueueBookingReport("viewer", FROM, TO))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(reports);
    }

    @Test
    void downloadsReadyReportWithDefensiveCopy() {
        when(users.findByLogin("admin")).thenReturn(Optional.of(user("admin", Role.ADMIN)));
        Report report = new Report();
        report.setParameters(
                Map.of("type", "bookings", "from", FROM.toString(), "to", TO.toString()));
        report.setStatus(ReportStatus.READY);
        report.setContent(new byte[] {1, 2, 3});
        ReportMetadataRepository metadata = mock(ReportMetadataRepository.class);
        when(metadata.getDownloadAvailable()).thenReturn(true);
        when(reports.findMetadataById(17L)).thenReturn(Optional.of(metadata));
        when(reports.findDownloadableById(17L)).thenReturn(Optional.of(report));

        var file = service.download("admin", 17);
        byte[] firstRead = file.content();
        firstRead[0] = 9;

        assertThat(file.filename()).isEqualTo("bookings-2030-01-01-2030-01-31.csv");
        assertThat(file.content()).containsExactly(1, 2, 3);
    }

    private User user(String login, Role role) {
        User user = new User();
        user.setLogin(login);
        user.setRole(role);
        return user;
    }
}
