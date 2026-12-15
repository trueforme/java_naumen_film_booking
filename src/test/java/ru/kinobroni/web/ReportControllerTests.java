package ru.kinobroni.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.kinobroni.config.AdminSecurityConfiguration;
import ru.kinobroni.config.ClockConfiguration;
import ru.kinobroni.domain.ReportStatus;
import ru.kinobroni.service.ReportService;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;
import ru.kinobroni.web.admin.AdminPageAdvice;
import ru.kinobroni.web.admin.AdminReportController;
import ru.kinobroni.web.api.AdminApiAdvice;
import ru.kinobroni.web.api.AdminReportApiController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@WebMvcTest({AdminReportController.class, AdminReportApiController.class})
@Import({
    AdminSecurityConfiguration.class,
    ClockConfiguration.class,
    AdminPageAdvice.class,
    AdminApiAdvice.class
})
@WithMockUser(username = "admin", roles = "ADMIN")
class ReportControllerTests {

    @Autowired private MockMvc mvc;

    @MockitoBean private ReportService reports;

    @Test
    void rendersReportFormAndHistory() throws Exception {
        when(reports.listReports("admin", 0, 20))
                .thenReturn(
                        new PageImpl<>(
                                List.of(
                                        report(17, ReportStatus.READY),
                                        report(18, ReportStatus.PENDING),
                                        report(19, ReportStatus.PROCESSING),
                                        report(20, ReportStatus.FAILED)),
                                PageRequest.of(0, 20),
                                4));

        mvc.perform(get("/admin/reports"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/reports/list"))
                .andExpect(content().string(containsString("Сформировать CSV")))
                .andExpect(content().string(containsString("/admin/reports/17/download")))
                .andExpect(content().string(containsString("В очереди")))
                .andExpect(content().string(containsString("Формируется")))
                .andExpect(content().string(containsString("Не удалось сформировать")))
                .andExpect(content().string(not(containsString("/admin/reports/18/download"))))
                .andExpect(content().string(not(containsString("/admin/reports/19/download"))))
                .andExpect(content().string(not(containsString("/admin/reports/20/download"))))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void queuesReportThroughCsrfProtectedForm() throws Exception {
        when(reports.enqueueBookingReport(
                        "admin", LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-31")))
                .thenReturn(report(17, ReportStatus.PENDING));

        mvc.perform(
                        post("/admin/reports")
                                .with(csrf())
                                .param("from", "2030-01-01")
                                .param("to", "2030-01-31"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/reports"))
                .andExpect(flash().attribute("queuedReportId", 17L))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    void downloadsCsvWithSafeHeaders() throws Exception {
        when(reports.download("admin", 17))
                .thenReturn(
                        new ReportFile("bookings-2030-01-01-2030-01-31.csv", new byte[] {1, 2}));

        mvc.perform(get("/admin/reports/17/download"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(content().bytes(new byte[] {1, 2}));
    }

    @Test
    @WithAnonymousUser
    void redirectsGuestOnFormAndRejectsGuestInApi() throws Exception {
        mvc.perform(post("/admin/reports").with(csrf()))
                .andExpect(redirectedUrl("http://localhost/login"));
        mvc.perform(post("/api/admin/reports").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reports/17")).andExpect(status().isUnauthorized());
        verifyNoInteractions(reports);
    }

    @Test
    @WithMockUser(roles = "USER")
    void rejectsRegularUserBeforeCallingService() throws Exception {
        mvc.perform(get("/admin/reports")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports/17")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports/17/download")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/reports").with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/reports").with(csrf())).andExpect(status().isForbidden());
        verifyNoInteractions(reports);
    }

    @Test
    void rejectsGenerationWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/reports").param("from", "2030-01-01").param("to", "2030-01-31"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/reports")).andExpect(status().isForbidden());
        verifyNoInteractions(reports);
    }

    private ReportView report(long id, ReportStatus status) {
        return new ReportView(
                id,
                "admin",
                LocalDate.parse("2030-01-01"),
                LocalDate.parse("2030-01-31"),
                status,
                Instant.parse("2030-02-01T10:00:00Z"),
                null,
                status == ReportStatus.READY ? 512 : 0,
                status == ReportStatus.READY);
    }
}
