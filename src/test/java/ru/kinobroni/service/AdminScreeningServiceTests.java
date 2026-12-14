package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.AuditEventRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.SeatRepository;
import ru.kinobroni.repository.UserRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

class AdminScreeningServiceTests {

    @Test
    void rejectsStartThatBecameDueWhileWaitingForHallLock() {
        var screenings = mock(ScreeningRepository.class);
        var screeningSeats = mock(ScreeningSeatRepository.class);
        var movies = mock(MovieRepository.class);
        var halls = mock(HallRepository.class);
        var seats = mock(SeatRepository.class);
        var clock = mock(Clock.class);
        var service =
                new AdminScreeningService(
                        screenings,
                        screeningSeats,
                        movies,
                        halls,
                        seats,
                        mock(BookingRepository.class),
                        mock(UserRepository.class),
                        mock(AuditEventRepository.class),
                        clock);
        Instant startsAt = Instant.parse("2099-01-01T10:00:00Z");
        var now = new AtomicReference<>(startsAt.minusSeconds(1));
        when(clock.instant()).thenAnswer(invocation -> now.get());
        when(halls.findByIdForUpdate(1L))
                .thenAnswer(
                        invocation -> {
                            now.set(startsAt);
                            return Optional.of(new Hall());
                        });
        var movie = new Movie();
        movie.setDurationMinutes(90);
        when(movies.findById(1L)).thenReturn(Optional.of(movie));
        when(seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(1L))
                .thenReturn(List.of(new Seat()));

        assertThatThrownBy(() -> service.create(1L, 1L, startsAt, BigDecimal.TEN))
                .isInstanceOfSatisfying(
                        InputValidationException.class,
                        error -> assertThat(error.getField()).isEqualTo("startsAt"));
        verifyNoInteractions(screenings, screeningSeats);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rechecksBothStartsAfterWaitingForTargetHall(boolean oldStartBecomesDue) {
        var screenings = mock(ScreeningRepository.class);
        var screeningSeats = mock(ScreeningSeatRepository.class);
        var halls = mock(HallRepository.class);
        var seats = mock(SeatRepository.class);
        var clock = mock(Clock.class);
        var service =
                new AdminScreeningService(
                        screenings,
                        screeningSeats,
                        mock(MovieRepository.class),
                        halls,
                        seats,
                        mock(BookingRepository.class),
                        mock(UserRepository.class),
                        mock(AuditEventRepository.class),
                        clock);
        Instant due = Instant.parse("2099-01-01T10:00:00Z");
        Instant oldStart = oldStartBecomesDue ? due : due.plusSeconds(60);
        Instant newStart = oldStartBecomesDue ? due.plusSeconds(60) : due;
        var now = new AtomicReference<>(due.minusSeconds(1));
        var oldHall = mock(Hall.class);
        when(oldHall.getId()).thenReturn(1L);
        var screening = new Screening();
        screening.setHall(oldHall);
        screening.setStatus(ScreeningStatus.SCHEDULED);
        screening.setStartsAt(oldStart);
        screening.setEndsAt(oldStart.plusSeconds(5400));
        when(clock.instant()).thenAnswer(invocation -> now.get());
        when(screenings.findByIdForUpdate(1L)).thenReturn(Optional.of(screening));
        when(halls.findByIdForUpdate(1L)).thenReturn(Optional.of(oldHall));
        when(halls.findByIdForUpdate(2L))
                .thenAnswer(
                        invocation -> {
                            now.set(due);
                            return Optional.of(new Hall());
                        });
        when(seats.findAllByHallIdOrderByRowNumberAscSeatNumberAsc(2L))
                .thenReturn(List.of(new Seat()));

        assertThatThrownBy(() -> service.update(1L, 2L, newStart, BigDecimal.TEN, 0L, "admin"))
                .isInstanceOf(
                        oldStartBecomesDue
                                ? ScreeningConflictException.class
                                : InputValidationException.class);
        assertThat(screening.getStartsAt()).isEqualTo(oldStart);
        assertThat(screening.getHall()).isSameAs(oldHall);
        verify(screenings, never()).saveAndFlush(any());
    }
}
