package ru.kinobroni.repository;

import jakarta.persistence.Tuple;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.kinobroni.domain.AuditEvent;

import java.time.Instant;
import java.util.List;

/** Выполняет запись и курсорное чтение событий аудита. */
public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {

    String JOURNAL_ROWS =
            """
            select event.id as id, event.createdAt as createdAt, actor.login as actorLogin,
                   event.action as action, event.entityType as entityType, event.entityId as entityId
            from AuditEvent event left join event.actor actor
            """;
    String JOURNAL_ORDER = " order by event.createdAt desc, event.id desc";

    @Query(JOURNAL_ROWS + JOURNAL_ORDER)
    List<Tuple> findNewestForAdmin(Limit limit);

    @Query(JOURNAL_ROWS + " where (event.createdAt, event.id) < (:createdAt, :id)" + JOURNAL_ORDER)
    List<Tuple> findOlderForAdmin(Instant createdAt, long id, Limit limit);
}
