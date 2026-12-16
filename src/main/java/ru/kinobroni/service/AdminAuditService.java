package ru.kinobroni.service;

import jakarta.persistence.Tuple;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.service.dto.AuditEventView;

import java.time.Instant;
import java.util.List;

/** Предоставляет административный журнал аудита с курсорной пагинацией. */
@Service
@Transactional(readOnly = true)
public class AdminAuditService {

    private static final int PAGE_SIZE = 20;

    private final AuditEventRepository events;

    public AdminAuditService(AuditEventRepository events) {
        this.events = events;
    }

    /** Лишняя строка определяет наличие продолжения, но не становится границей курсора. */
    public JournalPage listEvents(Cursor before) {
        Limit limit = Limit.of(PAGE_SIZE + 1);
        List<Tuple> rows =
                before == null
                        ? events.findNewestForAdmin(limit)
                        : events.findOlderForAdmin(before.createdAt(), before.id(), limit);
        List<AuditEventView> shown =
                rows.stream().limit(PAGE_SIZE).map(AdminAuditService::toView).toList();
        if (rows.size() <= PAGE_SIZE) {
            return new JournalPage(shown, null);
        }
        AuditEventView lastShown = shown.getLast();
        return new JournalPage(shown, new Cursor(lastShown.createdAt(), lastShown.id()));
    }

    private static AuditEventView toView(Tuple row) {
        return new AuditEventView(
                row.get("id", Long.class),
                row.get("createdAt", Instant.class),
                row.get("actorLogin", String.class),
                row.get("action", String.class),
                row.get("entityType", String.class),
                row.get("entityId", Long.class));
    }

    /**
     * Исключающая граница: точное время и ID последней показанной строки, не ID объекта.
     *
     * @param createdAt время создания
     * @param id идентификатор
     */
    public record Cursor(Instant createdAt, long id) {}

    /**
     * Страница журнала и курсор следующей страницы, если она существует.
     *
     * @param rows строки представления
     * @param next курсор следующей страницы или {@code null}
     */
    public record JournalPage(List<AuditEventView> rows, Cursor next) {}
}
