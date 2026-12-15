package ru.kinobroni.web.admin;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ru.kinobroni.service.AdminScreeningService;
import ru.kinobroni.service.HallNotFoundException;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.ScreeningCancellationService;
import ru.kinobroni.service.ScreeningConflictException;
import ru.kinobroni.service.dto.ScreeningStatusView;
import ru.kinobroni.service.dto.ScreeningView;

import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Map;

/** Обслуживает административные HTML-формы управления расписанием сеансов. */
@Controller
@RequestMapping("/admin/screenings")
public class AdminScreeningController {

    private final AdminScreeningService adminScreeningService;
    private final ScreeningCancellationService cancellation;
    private final Clock clock;

    public AdminScreeningController(
            AdminScreeningService adminScreeningService,
            ScreeningCancellationService cancellation,
            Clock clock) {
        this.adminScreeningService = adminScreeningService;
        this.cancellation = cancellation;
        this.clock = clock;
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable long id, Principal principal, RedirectAttributes redirect) {
        cancellation.cancel(id, principal.getName());
        redirect.addFlashAttribute("successMessage", "Сеанс отменён");
        return "redirect:/admin/screenings/" + id;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model) {
        model.addAttribute("page", adminScreeningService.list(page, size));
        return "admin/screenings/list";
    }

    @GetMapping("/{id}")
    public String details(@PathVariable long id, Model model) {
        ScreeningView screening = adminScreeningService.get(id);
        return detailsView(screening, adminScreeningService.editBlockReason(screening), model);
    }

    private String detailsView(ScreeningView screening, String reason, Model model) {
        model.addAttribute("screening", screening);
        model.addAttribute(
                "canCancel",
                screening.status() == ScreeningStatusView.SCHEDULED
                        && screening.startsAt().isAfter(clock.instant()));
        model.addAttribute("editBlockReason", reason);
        return "admin/screenings/details";
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable long id, Model model, HttpServletResponse response) {
        ScreeningView screening = adminScreeningService.get(id);
        String reason = adminScreeningService.editBlockReason(screening);
        if (reason != null) {
            response.setStatus(409);
            return detailsView(screening, reason, model);
        }
        model.addAttribute(
                "editForm",
                new ScreeningEditForm(
                        screening.hallId(),
                        DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(
                                screening.startsAt().atOffset(ZoneOffset.UTC)),
                        screening.price(),
                        screening.version()));
        return editView(screening, model);
    }

    @PostMapping("/{id}")
    public String update(
            @PathVariable long id,
            @ModelAttribute("editForm") ScreeningEditForm form,
            BindingResult errors,
            Principal principal,
            Model model,
            HttpServletResponse response,
            RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            for (var entry :
                    Map.of(
                                    "hallId", "Выберите зал",
                                    "price", "Укажите корректную цену")
                            .entrySet()) {
                if (errors.hasFieldErrors(entry.getKey())) {
                    model.addAttribute(entry.getKey() + "BindingError", entry.getValue());
                }
            }
            response.setStatus(400);
            return editView(adminScreeningService.get(id), model);
        }
        try {
            adminScreeningService.update(
                    id,
                    form.hallId(),
                    parseUtcStart(form.startsAt()),
                    form.price(),
                    form.expectedVersion(),
                    principal.getName());
            redirect.addFlashAttribute("successMessage", "Изменения сеанса сохранены");
            return "redirect:/admin/screenings/" + id;
        } catch (InputValidationException error) {
            errors.rejectValue(error.getField(), "screening.invalid", error.getMessage());
            response.setStatus(400);
        } catch (ScreeningConflictException error) {
            ScreeningView screening = adminScreeningService.get(id);
            String reason = adminScreeningService.editBlockReason(screening);
            response.setStatus(409);
            if (reason != null) {
                return detailsView(screening, reason, model);
            }
            errors.reject("screening.conflict", error.getMessage());
            return editView(screening, model);
        }
        return editView(adminScreeningService.get(id), model);
    }

    private static Instant parseUtcStart(String startsAt) {
        if (startsAt == null || startsAt.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(startsAt, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    .toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException error) {
            throw new InputValidationException(
                    "startsAt", "Укажите корректные дату и время в UTC без часового смещения");
        }
    }

    private String editView(ScreeningView screening, Model model) {
        model.addAttribute("screening", screening);
        var halls = new ArrayList<>(adminScreeningService.availableHalls());
        if (halls.stream().noneMatch(hall -> hall.id() == screening.hallId())) {
            halls.addFirst(
                    new AdminScreeningService.Option(
                            screening.hallId(), screening.hallName() + " (текущий зал)"));
        }
        model.addAttribute("halls", halls);
        return "admin/screenings/edit";
    }

    @GetMapping("/new")
    public String newScreening(Model model) {
        model.addAttribute("form", new ScreeningForm(null, null, null, null));
        return formView(model);
    }

    @PostMapping
    public String create(
            @ModelAttribute("form") ScreeningForm form,
            BindingResult errors,
            Model model,
            HttpServletResponse response,
            RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            response.setStatus(400);
            return formView(model);
        }
        try {
            ScreeningView created =
                    adminScreeningService.create(
                            form.movieId(),
                            form.hallId(),
                            form.startsAt() == null
                                    ? null
                                    : form.startsAt().toInstant(ZoneOffset.UTC),
                            form.price());
            redirect.addFlashAttribute("successMessage", "Сеанс создан");
            return "redirect:/admin/screenings/" + created.id();
        } catch (InputValidationException error) {
            errors.rejectValue(error.getField(), "screening.invalid", error.getMessage());
            response.setStatus(400);
        } catch (HallNotFoundException error) {
            errors.rejectValue("hallId", "screening.hall.missing", error.getMessage());
            response.setStatus(404);
        } catch (ScreeningConflictException error) {
            errors.reject("screening.conflict", error.getMessage());
            response.setStatus(409);
        }
        return formView(model);
    }

    private String formView(Model model) {
        model.addAttribute("options", adminScreeningService.creationOptions());
        return "admin/screenings/form";
    }
}
