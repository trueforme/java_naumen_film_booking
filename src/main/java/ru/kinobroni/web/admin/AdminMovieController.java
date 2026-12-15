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

import ru.kinobroni.service.AdminMovieService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.dto.MovieDraft;
import ru.kinobroni.service.dto.MovieView;

import java.math.BigDecimal;

/** Обслуживает административные HTML-формы управления фильмами. */
@Controller
@RequestMapping("/admin/movies")
public class AdminMovieController {

    private final AdminMovieService adminMovieService;

    public AdminMovieController(AdminMovieService adminMovieService) {
        this.adminMovieService = adminMovieService;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Model model) {
        model.addAttribute("page", adminMovieService.list(page, size));
        return "admin/movies/list";
    }

    @GetMapping("/new")
    public String newMovie(Model model) {
        model.addAttribute("form", new MovieDraft(null, null, null, null, null, false));
        return formView(null, model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable long id, Model model) {
        MovieView movie = adminMovieService.get(id);
        model.addAttribute(
                "form",
                new MovieDraft(
                        movie.title(),
                        movie.description(),
                        movie.genre(),
                        BigDecimal.valueOf(movie.durationMinutes()),
                        BigDecimal.valueOf(movie.ageRating()),
                        null));
        return formView(id, model);
    }

    @PostMapping
    public String create(
            @ModelAttribute("form") MovieDraft form,
            BindingResult errors,
            Model model,
            HttpServletResponse response,
            RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try {
                MovieView created = adminMovieService.create(form);
                redirect.addFlashAttribute("successMessage", "Фильм создан");
                return "redirect:/admin/movies/" + created.id() + "/edit";
            } catch (InputValidationException error) {
                errors.rejectValue(error.getField(), "movie.invalid", error.getMessage());
            }
        }
        response.setStatus(400);
        return formView(null, model);
    }

    @PostMapping("/{id}")
    public String update(
            @PathVariable long id,
            @ModelAttribute("form") MovieDraft form,
            BindingResult errors,
            Model model,
            HttpServletResponse response,
            RedirectAttributes redirect) {
        if (!errors.hasErrors()) {
            try {
                adminMovieService.update(id, form);
                redirect.addFlashAttribute("successMessage", "Фильм обновлён");
                return "redirect:/admin/movies/" + id + "/edit";
            } catch (InputValidationException error) {
                errors.rejectValue(error.getField(), "movie.invalid", error.getMessage());
            }
        }
        response.setStatus(400);
        return formView(id, model);
    }

    @PostMapping("/{id}/publication")
    public String publication(
            @PathVariable long id, @RequestParam boolean published, RedirectAttributes redirect) {
        adminMovieService.setPublished(id, published);
        redirect.addFlashAttribute(
                "successMessage", published ? "Фильм опубликован" : "Фильм скрыт");
        return "redirect:/admin/movies";
    }

    private String formView(Long id, Model model) {
        model.addAttribute("movieId", id);
        return "admin/movies/form";
    }
}
