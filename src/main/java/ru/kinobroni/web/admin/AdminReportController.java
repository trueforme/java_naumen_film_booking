package ru.kinobroni.web.admin;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ru.kinobroni.service.ReportService;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** Обслуживает страницы постановки отчётов в очередь и скачивания результата. */
@Controller
@RequestMapping("/admin/reports")
public class AdminReportController {

    private final ReportService reports;
    private final Clock clock;

    public AdminReportController(ReportService reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Principal principal,
            Model model) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        model.addAttribute("page", reports.listReports(principal.getName(), page, size));
        model.addAttribute("defaultFrom", today.minusDays(29));
        model.addAttribute("defaultTo", today);
        return "admin/reports/list";
    }

    @PostMapping
    public String generate(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Principal principal,
            RedirectAttributes redirect) {
        ReportView report = reports.enqueueBookingReport(principal.getName(), from, to);
        redirect.addFlashAttribute("queuedReportId", report.id());
        return "redirect:/admin/reports";
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        return csvResponse(reports.download(principal.getName(), id));
    }

    private ResponseEntity<byte[]> csvResponse(ReportFile report) {
        ContentDisposition disposition =
                ContentDisposition.attachment()
                        .filename(report.filename(), StandardCharsets.UTF_8)
                        .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .contentLength(report.content().length)
                .body(report.content());
    }
}
