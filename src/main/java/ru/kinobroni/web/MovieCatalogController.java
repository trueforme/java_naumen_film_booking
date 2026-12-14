package ru.kinobroni.web;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;

import ru.kinobroni.service.MovieCatalogService;
import ru.kinobroni.service.MovieNotFoundException;

import java.util.Map;

@Controller
@RequestMapping("/movies")
public class MovieCatalogController {

    private final MovieCatalogService catalog;

    public MovieCatalogController(MovieCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("movies", catalog.list());
        return "movies/list";
    }

    @GetMapping("/{movieId}")
    public String details(@PathVariable long movieId, Model model) {
        model.addAttribute("details", catalog.get(movieId));
        model.addAttribute("dateTimeFormat", ScreeningTimeFormat.UTC);
        return "movies/details";
    }

    @ExceptionHandler(MovieNotFoundException.class)
    public ModelAndView notFound() {
        return new ModelAndView("error", Map.of("status", 404), HttpStatus.NOT_FOUND);
    }
}
