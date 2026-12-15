package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Notification;
import ru.kinobroni.repository.NotificationRepository;
import ru.kinobroni.service.dto.NotificationView;

import java.time.Clock;

/** Выдаёт уведомления пользователя и управляет их состоянием прочтения. */
@Service
public class NotificationService {

    private static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<NotificationView> list(String login, int page, int size) {
        validateLogin(login);
        validatePage(page, size);
        PageRequest request =
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return notifications.findAllByUser_Login(login, request).map(this::toView);
    }

    @Transactional(readOnly = true)
    public long unreadCount(String login) {
        validateLogin(login);
        return notifications.countByUser_LoginAndReadAtIsNull(login);
    }

    @Transactional
    public void markRead(String login, long notificationId) {
        validateLogin(login);
        Notification notification =
                notifications
                        .findByIdAndUser_Login(notificationId, login)
                        .orElseThrow(() -> new NotificationNotFoundException(notificationId));
        if (notification.getReadAt() == null) {
            notification.setReadAt(clock.instant());
        }
    }

    @Transactional
    public int markAllRead(String login) {
        validateLogin(login);
        return notifications.markAllRead(login, clock.instant());
    }

    private void validateLogin(String login) {
        if (login == null || login.isBlank()) {
            throw new IllegalArgumentException("Не указан пользователь уведомлений");
        }
    }

    private void validatePage(int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InputValidationException(
                    "Размер страницы должен быть от 1 до " + MAX_PAGE_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
    }

    private NotificationView toView(Notification notification) {
        return new NotificationView(
                notification.getId(),
                notification.getMessage(),
                notification.getCreatedAt(),
                notification.getReadAt());
    }
}
