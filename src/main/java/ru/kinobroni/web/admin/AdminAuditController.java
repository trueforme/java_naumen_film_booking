package ru.kinobroni.web.admin;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ru.kinobroni.service.AdminAuditService;

@Controller
public class AdminAuditController {

    private final AdminAuditService audit;

    public AdminAuditController(AdminAuditService audit) {
        this.audit = audit;
    }

    @GetMapping("/admin/audit")
    public String list(@RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("page", audit.listEvents(page));
        return "admin/audit/list";
    }
}
