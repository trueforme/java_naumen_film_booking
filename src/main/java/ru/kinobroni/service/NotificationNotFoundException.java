package ru.kinobroni.service;

public class NotificationNotFoundException extends RuntimeException {

    public NotificationNotFoundException(long notificationId) {
        super("Уведомление " + notificationId + " не найдено");
    }
}
