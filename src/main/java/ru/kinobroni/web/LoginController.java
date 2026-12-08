package ru.kinobroni.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Отображает форму входа; её отправку обрабатывает Spring Security. */
@Controller
public class LoginController {

    /** Показывает страницу входа. */
    @GetMapping("/login")
    public String login() {
        return "login";
    }
}
