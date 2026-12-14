package ru.kinobroni.service.dto;

import java.time.Instant;

public record AuditEventView(
        long id,
        Instant createdAt,
        String actorLogin,
        String action,
        String entityType,
        Long entityId) {}
