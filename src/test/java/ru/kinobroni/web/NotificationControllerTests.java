package ru.kinobroni.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.kinobroni.config.AdminSecurityConfiguration;
import ru.kinobroni.service.NotificationNotFoundException;
import ru.kinobroni.service.NotificationService;
import ru.kinobroni.service.dto.NotificationView;

import java.time.Instant;
import java.util.List;

@WebMvcTest(NotificationController.class)
@Import(AdminSecurityConfiguration.class)
@WithMockUser(username = "viewer", roles = "USER")
class NotificationControllerTests {

    @Autowired private MockMvc mvc;

    @MockitoBean private NotificationService notifications;

    @Test
    void rendersOwnNotificationsUnreadBadgeAndEscapedMessage() throws Exception {
        NotificationView notification =
                new NotificationView(
                        7,
                        "Сеанс <script>bad()</script> отменён",
                        Instant.parse("2030-01-01T10:00:00Z"),
                        null);
        when(notifications.list("viewer", 0, 20))
                .thenReturn(new PageImpl<>(List.of(notification), PageRequest.of(0, 20), 1));
        when(notifications.unreadCount("viewer")).thenReturn(1L);

        mvc.perform(get("/account/notifications"))
                .andExpect(status().isOk())
                .andExpect(view().name("account/notifications"))
                .andExpect(content().string(containsString("01.01.2030 10:00")))
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "Сеанс &lt;script&gt;bad()&lt;/script&gt; отменён")))
                .andExpect(content().string(not(containsString("<script>bad()</script>"))))
                .andExpect(content().string(containsString("/account/notifications/7/read")))
                .andExpect(content().string(containsString("Непрочитанные уведомления")));
    }

    @Test
    void marksOneNotificationAndPreservesCurrentPage() throws Exception {
        mvc.perform(
                        post("/account/notifications/7/read")
                                .with(csrf())
                                .param("page", "2")
                                .param("size", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account/notifications?page=2&size=10"));

        verify(notifications).markRead("viewer", 7);
    }

    @Test
    void marksAllNotificationsAndShowsResult() throws Exception {
        when(notifications.markAllRead("viewer")).thenReturn(3);

        mvc.perform(post("/account/notifications/read-all").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/account/notifications"))
                .andExpect(
                        flash().attribute(
                                        "successMessage",
                                        "Все уведомления отмечены как прочитанные"));
    }

    @Test
    void rejectsWriteWithoutCsrf() throws Exception {
        mvc.perform(post("/account/notifications/7/read")).andExpect(status().isForbidden());
        verifyNoInteractions(notifications);
    }

    @Test
    @WithAnonymousUser
    void redirectsGuestToLogin() throws Exception {
        mvc.perform(get("/account/notifications"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("http://localhost/login"));
        verifyNoInteractions(notifications);
    }

    @Test
    void returnsNotFoundWithoutLeakingForeignNotification() throws Exception {
        doThrow(new NotificationNotFoundException(9)).when(notifications).markRead("viewer", 9);

        mvc.perform(post("/account/notifications/9/read").with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Уведомление 9 не найдено")));
    }
}
