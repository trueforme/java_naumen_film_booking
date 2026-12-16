package ru.kinobroni.web.admin;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import ru.kinobroni.service.AdminAuditService;
import ru.kinobroni.service.AdminAuditService.Cursor;
import ru.kinobroni.service.InputValidationException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** Отображает курсорную ленту событий административного аудита. */
@Controller
public class AdminAuditController {

    private static final Pattern UTC_TIME =
            Pattern.compile(
                    "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,6})?Z");
    private static final Pattern POSITIVE_ID = Pattern.compile("[1-9][0-9]{0,18}");

    private final AdminAuditService audit;

    public AdminAuditController(AdminAuditService audit) {
        this.audit = audit;
    }

    @GetMapping("/admin/audit")
    public String list(HttpServletRequest request, Model model) {
        if (request.getParameterMap().containsKey("page")) {
            throw new InputValidationException("Параметр page не поддерживается");
        }
        Cursor before =
                parseCursor(
                        request.getParameterValues("beforeTime"),
                        request.getParameterValues("beforeId"));
        model.addAttribute("journal", audit.listEvents(before));
        model.addAttribute("continuation", before != null);
        return "admin/audit/list";
    }

    /** Оба параметра должны передаваться ровно по одному: UTC-время с точностью БД и ID события. */
    private static Cursor parseCursor(String[] times, String[] ids) {
        if (times == null && ids == null) {
            return null;
        }
        if (times != null
                && times.length == 1
                && UTC_TIME.matcher(times[0]).matches()
                && ids != null
                && ids.length == 1
                && POSITIVE_ID.matcher(ids[0]).matches()) {
            try {
                LocalDateTime time =
                        LocalDateTime.parse(times[0].substring(0, times[0].length() - 1));
                return new Cursor(time.toInstant(ZoneOffset.UTC), Long.parseLong(ids[0]));
            } catch (DateTimeParseException | NumberFormatException ignored) {
                throw new InputValidationException("Некорректный курсор журнала");
            }
        }
        throw new InputValidationException("Некорректный курсор журнала");
    }
}
