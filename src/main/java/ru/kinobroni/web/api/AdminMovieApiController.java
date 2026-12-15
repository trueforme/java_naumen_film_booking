package ru.kinobroni.web.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import ru.kinobroni.service.AdminMovieService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.dto.MovieDraft;
import ru.kinobroni.service.dto.MovieView;

/** REST API создания, изменения и публикации фильмов. */
@RestController
@RequestMapping("/api/admin/movies")
public class AdminMovieApiController {

    private final AdminMovieService adminMovieService;

    public AdminMovieApiController(AdminMovieService adminMovieService) {
        this.adminMovieService = adminMovieService;
    }

    @GetMapping
    public PageResponse<MovieView> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(adminMovieService.list(page, size));
    }

    @GetMapping("/{id}")
    public MovieView details(@PathVariable long id) {
        return adminMovieService.get(id);
    }

    @PostMapping
    public ResponseEntity<MovieView> create(@RequestBody MovieDraft draft) {
        MovieView created = adminMovieService.create(draft);
        return ResponseEntity.created(
                        ServletUriComponentsBuilder.fromCurrentRequestUri()
                                .path("/{id}")
                                .buildAndExpand(created.id())
                                .toUri())
                .body(created);
    }

    @PutMapping("/{id}")
    public MovieView update(@PathVariable long id, @RequestBody MovieDraft draft) {
        return adminMovieService.update(id, draft);
    }

    @PutMapping("/{id}/publication")
    public MovieView publication(@PathVariable long id, @RequestBody PublicationRequest request) {
        if (request.published() == null) {
            throw new InputValidationException("published", "Укажите состояние публикации");
        }
        return adminMovieService.setPublished(id, request.published());
    }

    /**
     * Запрос на изменение публикации фильма.
     *
     * @param published признак публикации
     */
    public record PublicationRequest(Boolean published) {}
}
