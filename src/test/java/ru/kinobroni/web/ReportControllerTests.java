package ru.kinobroni.web;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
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
                .thenReturn(new PageImpl<>(List.of(report()), PageRequest.of(0, 20), 1));

        mvc.perform(get("/admin/reports"))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/reports/list"))
                .andExpect(content().string(containsString("Сформировать CSV")))
                .andExpect(content().string(containsString("/admin/reports/17/download")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void generatesReportThroughCsrfProtectedForm() throws Exception {
        when(reports.generateBookingReport(
                        "admin", LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-31")))
                .thenReturn(report());

        mvc.perform(
                        post("/admin/reports")
                                .with(csrf())
                                .param("from", "2030-01-01")
                                .param("to", "2030-01-31"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/reports?generated=17"))
                .andExpect(flash().attribute("successMessage", "CSV-отчёт сформирован"));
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
    void supportsSameBusinessLogicThroughAdminApi() throws Exception {
        when(reports.generateBookingReport(
                        "admin", LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-31")))
                .thenReturn(report());

        mvc.perform(
                        post("/api/admin/reports")
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"from\":\"2030-01-01\",\"to\":\"2030-01-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(17))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    @WithMockUser(roles = "USER")
    void rejectsRegularUserBeforeCallingService() throws Exception {
        mvc.perform(get("/admin/reports")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports")).andExpect(status().isForbidden());
        verifyNoInteractions(reports);
    }

    @Test
    void rejectsGenerationWithoutCsrf() throws Exception {
        mvc.perform(post("/admin/reports").param("from", "2030-01-01").param("to", "2030-01-31"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(reports);
    }

    private ReportView report() {
        return new ReportView(
                17,
                "admin",
                LocalDate.parse("2030-01-01"),
                LocalDate.parse("2030-01-31"),
                ReportStatus.READY,
                Instant.parse("2030-02-01T10:00:00Z"),
                Instant.parse("2030-02-01T10:00:01Z"),
                512);
    }
}
