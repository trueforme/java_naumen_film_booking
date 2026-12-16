package ru.kinobroni.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.domain.Movie;
import ru.kinobroni.repository.MovieRepository;
import ru.kinobroni.service.dto.MovieDraft;
import ru.kinobroni.service.dto.MovieView;

import java.math.BigDecimal;

/** Управляет фильмами и правилами их публикации в каталоге. */
@Service
@Transactional(readOnly = true)
public class AdminMovieService {

    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_GENRE_LENGTH = 100;
    private static final int MAX_PAGE_SIZE = 100;

    private final MovieRepository movies;

    public AdminMovieService(MovieRepository movies) {
        this.movies = movies;
    }

    public Page<MovieView> list(int page, int size) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InputValidationException(
                    "Размер страницы должен быть от 1 до " + MAX_PAGE_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new InputValidationException("Недопустимый номер страницы");
        }
        return movies.findAll(PageRequest.of(page, size, Sort.by("title", "id")))
                .map(AdminMovieService::toView);
    }

    public MovieView get(long id) {
        return toView(movies.findById(id).orElseThrow(() -> new MovieNotFoundException(id)));
    }

    @Transactional
    public MovieView create(MovieDraft draft) {
        Movie movie = new Movie();
        applyDetails(movie, draft);
        movie.setPublished(Boolean.TRUE.equals(draft.published()));
        return toView(movies.save(movie));
    }

    @Transactional
    public MovieView update(long id, MovieDraft draft) {
        Movie movie =
                movies.findByIdForUpdate(id).orElseThrow(() -> new MovieNotFoundException(id));
        applyDetails(movie, draft);
        return toView(movie);
    }

    @Transactional
    public MovieView setPublished(long id, boolean published) {
        Movie movie =
                movies.findByIdForUpdate(id).orElseThrow(() -> new MovieNotFoundException(id));
        movie.setPublished(published);
        return toView(movie);
    }

    private static void applyDetails(Movie movie, MovieDraft draft) {
        movie.setTitle(requireText(draft.title(), "title", "название", MAX_TITLE_LENGTH));
        movie.setDescription(
                requireText(draft.description(), "description", "описание", Integer.MAX_VALUE));
        movie.setGenre(requireText(draft.genre(), "genre", "жанр", MAX_GENRE_LENGTH));
        movie.setDurationMinutes(
                requireInteger(draft.durationMinutes(), "durationMinutes", "Длительность", 1));
        movie.setAgeRating(requireInteger(draft.ageRating(), "ageRating", "Возрастной рейтинг", 0));
    }

    private static String requireText(String value, String field, String label, int limit) {
        if (value == null || value.isBlank() || value.indexOf('\0') >= 0) {
            throw new InputValidationException(
                    field, "Укажите корректное значение поля «" + label + "»");
        }
        String normalized = value.strip();
        if (normalized.codePointCount(0, normalized.length()) > limit) {
            throw new InputValidationException(
                    field, "Поле «" + label + "» не должно превышать " + limit + " символов");
        }
        return normalized;
    }

    private static int requireInteger(BigDecimal value, String field, String label, int minimum) {
        if (value != null
                && value.compareTo(BigDecimal.valueOf(minimum)) >= 0
                && value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0
                && value.stripTrailingZeros().scale() <= 0) {
            return value.intValueExact();
        }
        throw new InputValidationException(
                field, label + ": укажите целое число от " + minimum + " до " + Integer.MAX_VALUE);
    }

    private static MovieView toView(Movie movie) {
        return new MovieView(
                movie.getId(),
                movie.getTitle(),
                movie.getDescription(),
                movie.getGenre(),
                movie.getDurationMinutes(),
                movie.getAgeRating(),
                movie.isPublished());
    }
}
