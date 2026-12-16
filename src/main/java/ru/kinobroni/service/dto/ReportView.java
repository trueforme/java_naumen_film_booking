package ru.kinobroni.service.dto;

import ru.kinobroni.domain.ReportStatus;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Метаданные задания на формирование отчёта.
 *
 * @param id идентификатор
 * @param requestedBy логин заказчика
 * @param from начальная дата периода включительно
 * @param to конечная дата периода включительно
 * @param status текущее состояние
 * @param createdAt время создания
 * @param completedAt время завершения или {@code null}
 * @param sizeBytes размер файла в байтах
 * @param downloadAvailable признак доступности скачивания
 */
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
