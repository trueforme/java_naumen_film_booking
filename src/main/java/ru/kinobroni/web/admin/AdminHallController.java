package ru.kinobroni.web.admin;

import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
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
import ru.kinobroni.service.HallService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.dto.HallLayout;

/** Страницы управления залами на общей бизнес-логике с API. */
@Controller
@RequestMapping("/admin/halls")
public class AdminHallController {

    private final HallService halls;

    public AdminHallController(HallService halls) {
        this.halls = halls;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "false") boolean includeArchived, Model model) {
        model.addAttribute("halls", halls.listHalls(includeArchived));
        model.addAttribute("includeArchived", includeArchived);
        return "admin/halls/list";
    }

    @GetMapping("/new")
    public String newHall(Model model) {
        return formView(new HallForm(), null, model);
    }

    @GetMapping("/{id}")
    public String details(@PathVariable long id, Model model) {
        HallLayout layout = halls.getLayout(id);
        model.addAttribute("layout", layout);
        model.addAttribute("seatCount", layout.rows().stream().mapToInt(row -> row.seats().size()).sum());
        return "admin/halls/details";
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable long id, Model model) {
        HallLayout layout = halls.getLayout(id);
        return formView(HallForm.from(layout), layout, model);
    }

    @PostMapping
    public String create(@ModelAttribute("form") HallForm form, BindingResult errors,
                         Model model, HttpServletResponse response, RedirectAttributes redirect) {
        try {
            HallLayout created = halls.createHall(form.getName(), form.rowSizes());
            redirect.addFlashAttribute("successMessage", "Зал создан");
            return "redirect:/admin/halls/" + created.hall().id();
        } catch (InputValidationException error) {
            rejectValidation(errors, error);
            response.setStatus(400);
            return formView(form, null, model);
        }
    }

    @PostMapping("/{id}")
    public String update(@PathVariable long id, @ModelAttribute("form") HallForm form, BindingResult errors,
                         Model model, HttpServletResponse response, RedirectAttributes redirect) {
        try {
            halls.updateHall(id, form.getName(), form.rowSizes());
            redirect.addFlashAttribute("successMessage", "Зал обновлён");
            return "redirect:/admin/halls/" + id;
        } catch (InputValidationException error) {
            rejectValidation(errors, error);
            response.setStatus(400);
            return formView(form, halls.getLayout(id), model);
        }
    }

    @PostMapping("/{id}/archive")
    public String archive(@PathVariable long id, RedirectAttributes redirect) {
        halls.archiveHall(id);
        redirect.addFlashAttribute("successMessage", "Зал архивирован");
        return "redirect:/admin/halls/" + id;
    }

    @PostMapping("/{id}/restore")
    public String restore(@PathVariable long id, RedirectAttributes redirect) {
        halls.restoreHall(id);
        redirect.addFlashAttribute("successMessage", "Зал разархивирован");
        return "redirect:/admin/halls/" + id;
    }

    private void rejectValidation(BindingResult errors, InputValidationException error) {
        if (error.getField() == null) {
            errors.reject("hall.invalid", error.getMessage());
        } else {
            errors.rejectValue(error.getField(), "hall.invalid", error.getMessage());
        }
    }

    private String formView(HallForm form, HallLayout layout, Model model) {
        boolean archived = layout != null && layout.hall().archived();
        boolean editingLocked = layout != null && layout.hall().editingLocked();
        if (editingLocked) {
            form.setSeatsPerRow(HallForm.from(layout).getSeatsPerRow());
        }
        if (form.getSeatsPerRow().isEmpty()) {
            form.setSeatsPerRow(List.of(""));
        }
        model.addAttribute("form", form);
        model.addAttribute("hallId", layout == null ? null : layout.hall().id());
        model.addAttribute("editing", layout != null);
        model.addAttribute("archived", archived);
        model.addAttribute("editingLocked", editingLocked);
        String title = layout == null ? "Создать зал" : "Редактировать зал";
        model.addAttribute("formTitle", editingLocked ? "Просмотр зала" : title);
        return "admin/halls/form";
    }
}
