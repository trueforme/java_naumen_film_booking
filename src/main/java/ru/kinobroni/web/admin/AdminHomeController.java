package ru.kinobroni.web.admin;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Отображает главную страницу административного интерфейса. */
@Controller
public class AdminHomeController {

    @GetMapping("/admin")
    public String index() {
        return "admin/index";
    }
}
