package ru.kinobroni.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Notification;

import java.time.Instant;
import java.util.Optional;

/** Хранит пользовательские уведомления и управляет отметками о прочтении. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findAllByUser_Login(String login, Pageable pageable);

    long countByUser_LoginAndReadAtIsNull(String login);

    Optional<Notification> findByIdAndUser_Login(long id, String login);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            """
            update Notification notification
            set notification.readAt = :readAt
            where notification.user.login = :login and notification.readAt is null
            """)
    int markAllRead(@Param("login") String login, @Param("readAt") Instant readAt);
}
