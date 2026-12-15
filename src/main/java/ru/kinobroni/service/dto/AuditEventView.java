package ru.kinobroni.service.dto;

import java.time.Instant;

/**
 * Строка административного журнала аудита.
 *
 * @param id идентификатор
 * @param createdAt время создания
 * @param actorLogin логин инициатора или {@code null}
 * @param action код действия
 * @param entityType тип затронутого объекта
 * @param entityId идентификатор затронутого объекта или {@code null}
 */
public record AuditEventView(
        long id,
        Instant createdAt,
        String actorLogin,
        String action,
        String entityType,
        Long entityId) {}
