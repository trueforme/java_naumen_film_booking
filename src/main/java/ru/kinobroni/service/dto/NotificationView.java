package ru.kinobroni.service.dto;

import java.time.Instant;

/**
 * Представление пользовательского уведомления и времени его прочтения.
 *
 * @param id идентификатор
 * @param message текст сообщения
 * @param createdAt время создания
 * @param readAt время прочтения или {@code null}
 */
public record NotificationView(long id, String message, Instant createdAt, Instant readAt) {

    public boolean read() {
        return readAt != null;
    }
}
