package ru.kinobroni.web;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.kinobroni.config.AdminSecurityConfiguration;
import ru.kinobroni.service.BookingQueryService;
import ru.kinobroni.service.HallService;
import ru.kinobroni.web.admin.AdminBookingController;
import ru.kinobroni.web.admin.AdminHallController;
import ru.kinobroni.web.admin.AdminHomeController;
import ru.kinobroni.web.api.AdminBookingApiController;
import ru.kinobroni.web.api.AdminHallApiController;

@WebMvcTest({
    AdminHomeController.class,
    AdminHallController.class,
    AdminBookingController.class,
    AdminHallApiController.class,
    AdminBookingApiController.class
})
@Import(AdminSecurityConfiguration.class)
@WithMockUser(roles = "ADMIN")
class AdminAccessTests {

    @Autowired private MockMvc mvc;

    @MockitoBean private HallService halls;

    @MockitoBean private BookingQueryService bookings;

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/admin",
                "/admin/halls",
                "/admin/halls/new",
                "/admin/bookings",
                "/admin/bookings/7",
                "/account/bookings"
            })
    @WithAnonymousUser
    void redirectsGuestsToLogin(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("http://localhost/login"));
        verifyNoInteractions(halls, bookings);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/admin/halls",
                "/api/admin/halls/1",
                "/api/admin/bookings",
                "/api/admin/bookings/7"
            })
    @WithAnonymousUser
    void rejectsUnauthenticatedApiRequests(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        verifyNoInteractions(halls, bookings);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin", "/api/admin/halls", "/api/admin/bookings"})
    @WithMockUser(roles = "USER")
    void rejectsRegularUser(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isForbidden());
        verifyNoInteractions(halls, bookings);
    }

    @Test
    @WithMockUser(roles = "USER")
    void rejectsRestoreForRegularUser() throws Exception {
        mvc.perform(post("/api/admin/halls/1/restore").with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/halls/1/restore").with(csrf())).andExpect(status().isForbidden());
        verifyNoInteractions(halls, bookings);
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /admin/halls",
        "POST, /admin/halls/1/restore",
        "POST, /api/admin/halls",
        "DELETE, /api/admin/halls/1",
        "POST, /api/admin/halls/1/restore"
    })
    void rejectsWritesWithoutCsrf(String method, String path) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(method), path)).andExpect(status().isForbidden());
        verifyNoInteractions(halls, bookings);
    }
}
