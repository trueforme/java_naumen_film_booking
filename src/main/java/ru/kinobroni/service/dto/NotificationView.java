package ru.kinobroni.service.dto;

import java.time.Instant;

public record NotificationView(long id, String message, Instant createdAt, Instant readAt) {

    public boolean read() {
        return readAt != null;
    }
}
