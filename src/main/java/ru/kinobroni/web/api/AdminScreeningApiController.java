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

import ru.kinobroni.service.AdminScreeningService;
import ru.kinobroni.service.ScreeningCancellationService;
import ru.kinobroni.service.dto.ScreeningView;

import java.math.BigDecimal;
import java.security.Principal;

/** REST API создания, изменения и отмены сеансов. */
@RestController
@RequestMapping("/api/admin/screenings")
public class AdminScreeningApiController {

    private final AdminScreeningService adminScreeningService;

    private final ScreeningCancellationService cancellation;

    public AdminScreeningApiController(
            AdminScreeningService adminScreeningService,
            ScreeningCancellationService cancellation) {
        this.adminScreeningService = adminScreeningService;
        this.cancellation = cancellation;
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable long id, Principal principal) {
        cancellation.cancel(id, principal.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public PageResponse<ScreeningView> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return PageResponse.from(adminScreeningService.list(page, size));
    }

    @GetMapping("/{id}")
    public ScreeningView details(@PathVariable long id) {
        return adminScreeningService.get(id);
    }

    @PutMapping("/{id}")
    public ScreeningView update(
            @PathVariable long id, @RequestBody EditRequest request, Principal principal) {
        return adminScreeningService.update(
                id,
                request.hallId(),
                ScreeningRequest.parseStart(request.startsAt()),
                request.price(),
                request.expectedVersion(),
                principal.getName());
    }

    /**
     * Запрос на изменение сеанса с версией для оптимистической блокировки.
     *
     * @param hallId идентификатор зала
     * @param startsAt время начала
     * @param price цена
     * @param expectedVersion ожидаемая версия данных
     */
    public record EditRequest(
            Long hallId, String startsAt, BigDecimal price, Long expectedVersion) {}

    @PostMapping
    public ResponseEntity<ScreeningView> create(@RequestBody ScreeningRequest request) {
        ScreeningView created =
                adminScreeningService.create(
                        request.movieId(),
                        request.hallId(),
                        request.startInstant(),
                        request.price());
        return ResponseEntity.created(
                        ServletUriComponentsBuilder.fromCurrentRequestUri()
                                .path("/{id}")
                                .buildAndExpand(created.id())
                                .toUri())
                .body(created);
    }
}
