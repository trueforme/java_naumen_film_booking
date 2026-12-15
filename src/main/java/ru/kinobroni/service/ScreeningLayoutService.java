package ru.kinobroni.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.service.dto.ScreeningLayout;
import ru.kinobroni.service.dto.ScreeningLayout.Place;
import ru.kinobroni.service.dto.ScreeningLayout.Row;
import ru.kinobroni.service.dto.ScreeningLayout.State;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Формирует пользовательскую схему мест сеанса с признаком доступности. */
@Service
public class ScreeningLayoutService {

    private static final Duration BOOKING_GRACE_PERIOD = Duration.ofMinutes(20);

    private final ScreeningRepository screenings;
    private final ScreeningSeatRepository seats;
    private final Clock clock;

    public ScreeningLayoutService(
            ScreeningRepository screenings, ScreeningSeatRepository seats, Clock clock) {
        this.screenings = screenings;
        this.seats = seats;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ScreeningLayout get(long screeningId) {
        Screening screening =
                screenings
                        .findByIdAndMoviePublishedTrue(screeningId)
                        .orElseThrow(() -> new ScreeningNotFoundException(screeningId));
        State state = bookingState(screening, clock.instant());
        Map<Integer, List<Place>> rows = new LinkedHashMap<>();
        for (var place : seats.findLayout(screeningId)) {
            var seat = place.getSeat();
            rows.computeIfAbsent(seat.getRowNumber(), row -> new ArrayList<>())
                    .add(
                            new Place(
                                    place.getId(),
                                    seat.getSeatNumber(),
                                    state == State.OPEN && place.getCurrentBookingItem() == null));
        }
        return new ScreeningLayout(
                screeningId,
                screening.getVersion(),
                screening.getMovie().getTitle(),
                screening.getHall().getName(),
                screening.getStartsAt(),
                screening.getPrice(),
                state,
                rows.entrySet().stream()
                        .map(row -> new Row(row.getKey(), List.copyOf(row.getValue())))
                        .toList());
    }

    static State bookingState(Screening screening, Instant now) {
        if (screening.getStatus() == ScreeningStatus.CANCELLED) {
            return State.CANCELLED;
        }
        return screening.getStartsAt().isAfter(bookingStartsAfter(now))
                        && now.isBefore(screening.getEndsAt())
                ? State.OPEN
                : State.CLOSED;
    }

    static Instant bookingStartsAfter(Instant now) {
        return now.minus(BOOKING_GRACE_PERIOD);
    }
}
