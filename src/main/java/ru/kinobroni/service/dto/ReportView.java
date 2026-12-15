package ru.kinobroni.service.dto;

import ru.kinobroni.domain.ReportStatus;

import java.time.Instant;
import java.time.LocalDate;

public record ReportView(
        long id,
        String requestedBy,
        LocalDate from,
        LocalDate to,
        ReportStatus status,
        Instant createdAt,
        Instant completedAt,
        int sizeBytes,
        boolean downloadAvailable) {}
