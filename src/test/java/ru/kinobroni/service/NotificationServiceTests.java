package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import ru.kinobroni.domain.Notification;
import ru.kinobroni.repository.NotificationRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

class NotificationServiceTests {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final NotificationService service =
            new NotificationService(notifications, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void listsOnlyRequestedUsersNotificationsNewestFirst() {
        Notification notification = notification(7, null);
        PageRequest request =
                PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        when(notifications.findAllByUser_Login("viewer", request))
                .thenReturn(new PageImpl<>(List.of(notification), request, 1));

        var page = service.list("viewer", 0, 20);

        assertThat(page.getContent())
                .singleElement()
                .satisfies(
                        view -> {
                            assertThat(view.id()).isEqualTo(7);
                            assertThat(view.message()).isEqualTo("Сеанс отменён");
                            assertThat(view.read()).isFalse();
                        });
    }

    @Test
    void marksOwnedNotificationReadAtCurrentTime() {
        Notification notification = notification(7, null);
        when(notifications.findByIdAndUser_Login(7, "viewer"))
                .thenReturn(Optional.of(notification));

        service.markRead("viewer", 7);

        assertThat(notification.getReadAt()).isEqualTo(NOW);
    }

    @Test
    void doesNotChangeTimestampWhenNotificationIsAlreadyRead() {
        Instant original = NOW.minusSeconds(60);
        Notification notification = notification(7, original);
        when(notifications.findByIdAndUser_Login(7, "viewer"))
                .thenReturn(Optional.of(notification));

        service.markRead("viewer", 7);

        assertThat(notification.getReadAt()).isEqualTo(original);
    }

    @Test
    void refusesNotificationNotOwnedByCurrentUser() {
        when(notifications.findByIdAndUser_Login(9, "viewer")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead("viewer", 9))
                .isInstanceOf(NotificationNotFoundException.class);
    }

    @Test
    void marksAllCurrentUsersNotifications() {
        when(notifications.markAllRead("viewer", NOW)).thenReturn(3);

        assertThat(service.markAllRead("viewer")).isEqualTo(3);
        verify(notifications).markAllRead("viewer", NOW);
    }

    @Test
    void validatesPaginationBeforeQueryingDatabase() {
        assertThatThrownBy(() -> service.list("viewer", -1, 20))
                .isInstanceOf(InputValidationException.class);
        assertThatThrownBy(() -> service.list("viewer", 0, 101))
                .isInstanceOf(InputValidationException.class);
        verifyNoInteractions(notifications);
    }

    private Notification notification(long id, Instant readAt) {
        Notification notification = new Notification();
        ReflectionTestUtils.setField(notification, "id", id);
        notification.setMessage("Сеанс отменён");
        notification.setCreatedAt(NOW.minusSeconds(120));
        notification.setReadAt(readAt);
        return notification;
    }
}
