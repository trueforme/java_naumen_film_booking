package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.service.dto.MovieCatalogView;
import ru.kinobroni.service.dto.MovieCatalogView.MovieSummary;
import ru.kinobroni.service.dto.MovieCatalogView.Showtime;
import ru.kinobroni.service.dto.ScreeningLayout.State;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Формирует публичный каталог опубликованных фильмов и доступных сеансов. */
@Service
public class MovieCatalogService {

    private static final int PAGE_SIZE = 20;

    private final MovieRepository movies;
    private final ScreeningRepository screenings;
    private final ScreeningSeatRepository seats;
    private final Clock clock;

    public MovieCatalogService(
            MovieRepository movies,
            ScreeningRepository screenings,
            ScreeningSeatRepository seats,
            Clock clock) {
        this.movies = movies;
        this.screenings = screenings;
        this.seats = seats;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<MovieSummary> list(int page) {
        if (page < 0 || page > Integer.MAX_VALUE / PAGE_SIZE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
        return movies.findAllByPublishedTrueOrderByTitleAscIdAsc(PageRequest.of(page, PAGE_SIZE))
                .map(MovieCatalogService::summarize);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MovieCatalogView get(long movieId) {
        Movie movie =
                movies.findByIdAndPublishedTrue(movieId)
                        .orElseThrow(() -> new MovieNotFoundException(movieId));
        Instant now = clock.instant();
        List<Screening> openScreenings =
                screenings
                        .findScheduleCandidates(
                                movieId, ScreeningLayoutService.bookingStartsAfter(now))
                        .stream()
                        .filter(
                                screening ->
                                        ScreeningLayoutService.bookingState(screening, now)
                                                == State.OPEN)
                        .toList();
        Set<Long> withFreeSeats =
                openScreenings.isEmpty()
                        ? Set.of()
                        : Set.copyOf(
                                seats.findScreeningIdsWithFreeSeats(
                                        openScreenings.stream().map(Screening::getId).toList()));
        List<Showtime> showtimes =
                openScreenings.stream()
                        .map(
                                screening ->
                                        new Showtime(
                                                screening.getId(),
                                                screening.getStartsAt(),
                                                screening.getHall().getName(),
                                                screening.getPrice(),
                                                withFreeSeats.contains(screening.getId())))
                        .toList();
        return new MovieCatalogView(summarize(movie), movie.getDescription(), showtimes);
    }

    private static MovieSummary summarize(Movie movie) {
        return new MovieSummary(
                movie.getId(),
                movie.getTitle(),
                movie.getGenre(),
                movie.getDurationMinutes(),
                movie.getAgeRating());
    }
}
