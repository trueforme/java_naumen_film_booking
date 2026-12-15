package ru.kinobroni.service;

/** Сообщает, что пользовательское уведомление не найдено. */
public class NotificationNotFoundException extends RuntimeException {

    public NotificationNotFoundException(long notificationId) {
        super("Уведомление " + notificationId + " не найдено");
    }
}
