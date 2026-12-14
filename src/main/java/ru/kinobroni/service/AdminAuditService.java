package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.service.dto.AuditEventView;

@Service
@Transactional(readOnly = true)
public class AdminAuditService {

    private static final int PAGE_SIZE = 20;

    private final AuditEventRepository events;

    public AdminAuditService(AuditEventRepository events) {
        this.events = events;
    }

    public Page<AuditEventView> listEvents(int page) {
        if (page < 0 || (long) page * PAGE_SIZE > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
        return events.findPageForAdmin(PageRequest.of(page, PAGE_SIZE));
    }
}
