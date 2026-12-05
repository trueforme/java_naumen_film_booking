package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Notification;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
}
