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
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

@Controller
@RequestMapping("/admin/screenings")
public class AdminScreeningController {

    private static final DateTimeFormatter SCREENING_TIME =
            new DateTimeFormatterBuilder()
                    .appendPattern("dd.MM.yyyy HH:mm:ss")
                    .appendFraction(ChronoField.NANO_OF_SECOND, 0, 6, true)
                    .toFormatter()
                    .withZone(ZoneOffset.UTC);

    private final AdminScreeningService screenings;
    private final ScreeningCancellationService cancellation;
    private final Clock clock;

    @ModelAttribute("screeningTimeFormat")
    public DateTimeFormatter screeningTimeFormat() {
        return SCREENING_TIME;
    }

    public AdminScreeningController(
            AdminScreeningService screenings,
            ScreeningCancellationService cancellation,
            Clock clock) {
        this.screenings = screenings;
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
        model.addAttribute("page", screenings.list(page, size));
        return "admin/screenings/list";
    }

    @GetMapping("/{id}")
    public String details(@PathVariable long id, Model model) {
        ScreeningView screening = screenings.get(id);
        model.addAttribute("screening", screening);
        model.addAttribute(
                "canCancel",
                screening.status() == ScreeningStatusView.SCHEDULED
                        && screening.startsAt().isAfter(clock.instant()));
        return "admin/screenings/details";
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
                    screenings.create(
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
        model.addAttribute("options", screenings.creationOptions());
        return "admin/screenings/form";
    }
}
