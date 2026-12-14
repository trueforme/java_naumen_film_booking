package ru.kinobroni.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Movie;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.service.dto.MovieCatalogView;
import ru.kinobroni.service.dto.MovieCatalogView.MovieSummary;
import ru.kinobroni.service.dto.MovieCatalogView.Showtime;
import ru.kinobroni.service.dto.ScreeningLayout.State;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class MovieCatalogService {

    private final MovieRepository movies;
    private final ScreeningRepository screenings;
    private final Clock clock;

    public MovieCatalogService(
            MovieRepository movies, ScreeningRepository screenings, Clock clock) {
        this.movies = movies;
        this.screenings = screenings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MovieSummary> list() {
        return movies.findAllByPublishedTrueOrderByTitleAscIdAsc().stream()
                .map(MovieCatalogService::summarize)
                .toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MovieCatalogView get(long movieId) {
        Movie movie =
                movies.findByIdAndPublishedTrue(movieId)
                        .orElseThrow(() -> new MovieNotFoundException(movieId));
        Instant now = clock.instant();
        List<Showtime> showtimes =
                screenings
                        .findScheduleCandidates(
                                movieId, ScreeningLayoutService.bookingStartsAfter(now))
                        .stream()
                        .filter(
                                screening ->
                                        ScreeningLayoutService.bookingState(screening, now)
                                                == State.OPEN)
                        .map(
                                screening ->
                                        new Showtime(
                                                screening.getId(),
                                                screening.getStartsAt(),
                                                screening.getHall().getName(),
                                                screening.getPrice()))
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
