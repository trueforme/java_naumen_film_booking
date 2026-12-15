package ru.kinobroni.web.api;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import ru.kinobroni.service.ReportNotReadyException;
import ru.kinobroni.service.ReportService;
import ru.kinobroni.service.dto.ReportFile;
import ru.kinobroni.service.dto.ReportView;
import ru.kinobroni.web.AdminError;

import java.nio.charset.StandardCharsets;
import java.security.Principal;

/** REST API постановки отчётов в очередь и получения готовых файлов. */
@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportApiController {

    private final ReportService reports;

    public AdminReportApiController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public PageResponse<ReportView> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Principal principal) {
        return PageResponse.from(reports.listReports(principal.getName(), page, size));
    }

    @PostMapping
    public ResponseEntity<ReportView> generate(
            @RequestBody ReportRequest request, Principal principal) {
        ReportView report =
                reports.enqueueBookingReport(principal.getName(), request.from(), request.to());
        var location =
                ServletUriComponentsBuilder.fromCurrentContextPath()
                        .path("/api/admin/reports/{id}")
                        .buildAndExpand(report.id())
                        .toUri();
        return ResponseEntity.accepted().location(location).body(report);
    }

    @GetMapping("/{id}")
    public ReportView get(@PathVariable long id, Principal principal) {
        return reports.getReport(principal.getName(), id);
    }

    @ExceptionHandler(ReportNotReadyException.class)
    ResponseEntity<AdminError> reportNotReady(ReportNotReadyException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AdminError(HttpStatus.CONFLICT.value(), error.getMessage()));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable long id, Principal principal) {
        ReportFile report = reports.download(principal.getName(), id);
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
