package ru.kinobroni.web;

import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.NotificationNotFoundException;
import ru.kinobroni.service.NotificationService;

import java.security.Principal;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/** Отображает уведомления пользователя и обрабатывает отметку о прочтении. */
@Controller
@RequestMapping("/account/notifications")
public class NotificationController {

    private static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneOffset.UTC);

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Principal principal,
            Model model) {
        model.addAttribute("page", notifications.list(principal.getName(), page, size));
        model.addAttribute("dateTimeFormat", DATE_TIME_FORMAT);
        return "account/notifications";
    }

    @PostMapping("/{id}/read")
    public String markRead(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            Principal principal,
            RedirectAttributes redirect) {
        notifications.markRead(principal.getName(), id);
        redirect.addAttribute("page", page);
        redirect.addAttribute("size", size);
        return "redirect:/account/notifications";
    }

    @PostMapping("/read-all")
    public String markAllRead(Principal principal, RedirectAttributes redirect) {
        int updated = notifications.markAllRead(principal.getName());
        redirect.addFlashAttribute(
                "successMessage",
                updated == 0
                        ? "Непрочитанных уведомлений нет"
                        : "Все уведомления отмечены как прочитанные");
        return "redirect:/account/notifications";
    }

    @ExceptionHandler({NotificationNotFoundException.class, InputValidationException.class})
    public ModelAndView handleClientError(RuntimeException exception) {
        int status = exception instanceof NotificationNotFoundException ? 404 : 400;
        return new ModelAndView(
                "error",
                Map.of("status", status, "errorDetail", exception.getMessage()),
                HttpStatusCode.valueOf(status));
    }
}
