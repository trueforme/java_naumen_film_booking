package ru.kinobroni.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.RegistrationService;

/** Отображает форму регистрации и создаёт новые учётные записи. */
@Controller
public class RegistrationController {

    private final RegistrationService registration;

    public RegistrationController(RegistrationService registration) {
        this.registration = registration;
    }

    @GetMapping("/register")
    public String registrationForm() {
        return "register";
    }

    @PostMapping("/register")
    public String register(
            @RequestParam(name = "login", defaultValue = "") String login,
            @RequestParam(name = "password", defaultValue = "") String password,
            Model model,
            RedirectAttributes redirect) {
        try {
            registration.register(login, password);
        } catch (InputValidationException error) {
            model.addAttribute("login", login);
            model.addAttribute("errorField", error.getField());
            model.addAttribute("registrationError", error.getMessage());
            return "register";
        }
        redirect.addFlashAttribute("successMessage", "Аккаунт создан. Теперь можно войти.");
        return "redirect:/login";
    }
}
