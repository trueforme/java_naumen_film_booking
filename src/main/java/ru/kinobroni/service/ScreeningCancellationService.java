package ru.kinobroni.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.AuditEvent;
import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.Notification;
import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.domain.User;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.NotificationRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ScreeningCancellationService {

    private static final String REASON = "Сеанс отменён кинотеатром";

    private final ScreeningRepository screenings;
    private final BookingRepository bookings;
    private final ScreeningSeatRepository screeningSeats;
    private final NotificationRepository notifications;
    private final AuditEventRepository auditEvents;
    private final UserRepository users;
    private final Clock clock;

    public ScreeningCancellationService(
            ScreeningRepository screenings,
            BookingRepository bookings,
            ScreeningSeatRepository screeningSeats,
            NotificationRepository notifications,
            AuditEventRepository auditEvents,
            UserRepository users,
            Clock clock) {
        this.screenings = screenings;
        this.bookings = bookings;
        this.screeningSeats = screeningSeats;
        this.notifications = notifications;
        this.auditEvents = auditEvents;
        this.users = users;
        this.clock = clock;
    }

    /** Отмена и все её последствия фиксируются вместе под блокировкой сеанса. */
    @Transactional
    public void cancel(long screeningId, String actorLogin) {
        User actor =
                users.findByLogin(actorLogin)
                        .filter(user -> user.getRole() == Role.ADMIN)
                        .orElseThrow(
                                () ->
                                        new AccessDeniedException(
                                                "Недостаточно прав для отмены сеанса"));
        Screening screening =
                screenings
                        .findByIdForUpdate(screeningId)
                        .orElseThrow(() -> new ScreeningNotFoundException(screeningId));
        if (screening.getStatus() == ScreeningStatus.CANCELLED) {
            return;
        }
        Instant now = clock.instant();
        if (!screening.getStartsAt().isAfter(now)) {
            throw new ScreeningConflictException("Начавшийся сеанс нельзя отменить");
        }
        screening.setStatus(ScreeningStatus.CANCELLED);
        List<Booking> activeBookings =
                bookings.findAllByScreeningIdAndStatus(screeningId, BookingStatus.ACTIVE);
        Set<Long> notified = new HashSet<>();
        for (Booking booking : activeBookings) {
            booking.setStatus(BookingStatus.CANCELLED);
            // Часы узла, записавшего бронь, могут идти вперёд.
            Instant createdAt = booking.getCreatedAt();
            booking.setCancelledAt(createdAt.isAfter(now) ? createdAt : now);
            booking.setCancellationReason(REASON);
            User recipient = booking.getUser();
            if (notified.add(recipient.getId())) {
                Notification notification = new Notification();
                notification.setUser(recipient);
                notification.setMessage(
                        REASON
                                + ": «"
                                + screening.getMovie().getTitle()
                                + "», сеанс №"
                                + screeningId);
                notification.setCreatedAt(now);
                notifications.save(notification);
            }
        }
        screeningSeats.clearCurrentAssignments(screeningId);

        AuditEvent event = new AuditEvent();
        event.setActor(actor);
        event.setAction("SCREENING_CANCELLED");
        event.setEntityType("SCREENING");
        event.setEntityId(screeningId);
        event.setCreatedAt(now);
        event.setDetails(Map.of("cancelledBookings", activeBookings.size()));
        auditEvents.save(event);
    }
}
