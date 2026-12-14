package ru.kinobroni.service;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.service.dto.AuditEventView;

import java.time.Instant;
import java.util.List;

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
        List<AuditEventView> rows =
                before == null
                        ? events.findNewestForAdmin(limit)
                        : events.findOlderForAdmin(before.createdAt(), before.id(), limit);
        if (rows.size() <= PAGE_SIZE) {
            return new JournalPage(List.copyOf(rows), null);
        }
        AuditEventView lastShown = rows.get(PAGE_SIZE - 1);
        return new JournalPage(
                List.copyOf(rows.subList(0, PAGE_SIZE)),
                new Cursor(lastShown.createdAt(), lastShown.id()));
    }

    /** Исключающая граница: точное время и ID последней показанной строки, не ID объекта. */
    public record Cursor(Instant createdAt, long id) {}

    public record JournalPage(List<AuditEventView> rows, Cursor next) {}
}
