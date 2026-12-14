package ru.kinobroni.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.service.dto.AuditEventView;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    @Query(
            value =
                    """
            select new ru.kinobroni.service.dto.AuditEventView(
                event.createdAt, actor.login, event.action, event.entityType, event.entityId)
            from AuditEvent event left join event.actor actor
            order by event.createdAt desc, event.id desc
            """,
            countQuery = "select count(event) from AuditEvent event")
    Page<AuditEventView> findPageForAdmin(Pageable pageable);
}
