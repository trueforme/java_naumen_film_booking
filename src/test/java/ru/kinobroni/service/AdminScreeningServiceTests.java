package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.SeatRepository;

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
                new AdminScreeningService(screenings, screeningSeats, movies, halls, seats, clock);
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
}
