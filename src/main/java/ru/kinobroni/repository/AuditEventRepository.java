package ru.kinobroni.repository;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.service.dto.AuditEventView;

import java.time.Instant;
import java.util.List;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    String JOURNAL_ROWS =
            """
            select new ru.kinobroni.service.dto.AuditEventView(
                event.id, event.createdAt, actor.login, event.action, event.entityType, event.entityId)
            from AuditEvent event left join event.actor actor
            """;
    String JOURNAL_ORDER = " order by event.createdAt desc, event.id desc";

    @Query(JOURNAL_ROWS + JOURNAL_ORDER)
    List<AuditEventView> findNewestForAdmin(Limit limit);

    @Query(JOURNAL_ROWS + " where (event.createdAt, event.id) < (:createdAt, :id)" + JOURNAL_ORDER)
    List<AuditEventView> findOlderForAdmin(Instant createdAt, long id, Limit limit);
}
