package ru.kinobroni.web;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import ru.kinobroni.service.NotificationService;

/** Добавляет в навигацию число непрочитанных уведомлений текущего пользователя. */
@ControllerAdvice
public class NotificationNavigationAdvice {

    private final ObjectProvider<NotificationService> notificationServices;

    public NotificationNavigationAdvice(ObjectProvider<NotificationService> notificationServices) {
        this.notificationServices = notificationServices;
    }

    @ModelAttribute("unreadNotificationCount")
    public long unreadNotificationCount(Authentication authentication, HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())
                || authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return 0;
        }
        NotificationService service = notificationServices.getIfAvailable();
        return service == null ? 0 : service.unreadCount(authentication.getName());
    }
}
