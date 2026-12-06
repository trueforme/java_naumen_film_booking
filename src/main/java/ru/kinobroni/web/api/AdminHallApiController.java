package ru.kinobroni.web.api;

import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.kinobroni.service.HallService;
import ru.kinobroni.service.dto.HallLayout;
import ru.kinobroni.service.dto.HallSummary;

/** API управления залами; удаление архивирует зал и сохраняет историю. */
@RestController
@RequestMapping("/api/admin/halls")
public class AdminHallApiController {

    private final HallService halls;

    public AdminHallApiController(HallService halls) {
        this.halls = halls;
    }

    @GetMapping
    public List<HallSummary> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return halls.listHalls(includeArchived);
    }

    @GetMapping("/{id}")
    public HallLayout get(@PathVariable long id) {
        return halls.getLayout(id);
    }

    @PostMapping
    public ResponseEntity<HallLayout> create(@RequestBody HallRequest request) {
        HallLayout created = halls.createHall(request.name(), request.seatsPerRow());
        return ResponseEntity.created(URI.create("/api/admin/halls/" + created.hall().id())).body(created);
    }

    @PutMapping("/{id}")
    public HallLayout update(@PathVariable long id, @RequestBody HallRequest request) {
        return halls.updateHall(id, request.name(), request.seatsPerRow());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> archive(@PathVariable long id) {
        halls.archiveHall(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/restore")
    public HallSummary restore(@PathVariable long id) {
        return halls.restoreHall(id);
    }
}
