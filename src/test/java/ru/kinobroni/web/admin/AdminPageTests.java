package ru.kinobroni.web.admin;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.kinobroni.config.AdminSecurityConfiguration;
import ru.kinobroni.service.BookingNotFoundException;
import ru.kinobroni.service.BookingQueryService;
import ru.kinobroni.service.HallConflictException;
import ru.kinobroni.service.HallService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.web.AdminTestData;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest({AdminHomeController.class, AdminHallController.class, AdminBookingController.class})
@Import({AdminSecurityConfiguration.class, AdminPageAdvice.class})
@WithMockUser(roles = "ADMIN")
class AdminPageTests {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private HallService halls;

    @MockitoBean
    private BookingQueryService bookings;

    @Test
    void rendersAdminNavigation() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isOk())
                .andExpect(content().string(containsString("/admin/halls")))
                .andExpect(content().string(containsString("/admin/bookings")));
    }

    @Test
    void rendersHallListAndEscapesNames() throws Exception {
        when(halls.listHalls(false)).thenReturn(List.of(AdminTestData.hall(false).hall()));
        mvc.perform(get("/admin/halls")).andExpect(status().isOk())
                .andExpect(content().string(containsString("&lt;script&gt;bad()&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>bad()</script>"))));
    }

    @Test
    void rendersHallSchemeAndArchiveFormWithCsrf() throws Exception {
        when(halls.getLayout(1)).thenReturn(AdminTestData.hall(false));
        mvc.perform(get("/admin/halls/1")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Ряд 2")))
                .andExpect(content().string(containsString("data-seat-id=\"13\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void rendersCreateAndEditForms() throws Exception {
        when(halls.getLayout(1)).thenReturn(AdminTestData.hall(false));
        mvc.perform(get("/admin/halls/new")).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(get("/admin/halls/1/edit")).andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"2\"")))
                .andExpect(content().string(containsString("value=\"1\"")));
    }

    @Test
    void createsHallAndRedirects() throws Exception {
        when(halls.createHall("Зал", List.of(2, 1))).thenReturn(AdminTestData.hall(false));
        mvc.perform(post("/admin/halls").with(csrf()).param("name", "Зал").param("seatsPerRow", "2", "1"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/halls/1"))
                .andExpect(flash().attribute("successMessage", "Зал создан"));
    }

    @Test
    void keepsFormValuesAndShowsParsingError() throws Exception {
        mvc.perform(post("/admin/halls").with(csrf()).param("name", "Мой зал").param("seatsPerRow", "2", "wrong", "1"))
                .andExpect(status().isBadRequest()).andExpect(view().name("admin/halls/form"))
                .andExpect(model().attributeHasFieldErrors("form", "seatsPerRow[1]"))
                .andExpect(content().string(containsString("Мой зал")))
                .andExpect(content().string(containsString("value=\"2\"")))
                .andExpect(content().string(containsString("value=\"wrong\"")))
                .andExpect(content().string(containsString("целое число мест в каждом ряду")));
        verifyNoInteractions(halls);
    }

    @Test
    void showsServiceValidationError() throws Exception {
        when(halls.createHall("", List.of(1))).thenThrow(new InputValidationException("name", "Укажите название зала"));
        mvc.perform(post("/admin/halls").with(csrf()).param("name", "").param("seatsPerRow", "1"))
                .andExpect(status().isBadRequest()).andExpect(model().attributeHasFieldErrors("form", "name"))
                .andExpect(content().string(containsString("Укажите название зала")));
    }

    @Test
    void updatesArchivesAndRestoresHall() throws Exception {
        mvc.perform(post("/admin/halls/1").with(csrf()).param("name", "Зал").param("seatsPerRow", "2", "1"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/halls/1"));
        verify(halls).updateHall(1, "Зал", List.of(2, 1));
        mvc.perform(post("/admin/halls/1/archive").with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/halls/1"));
        verify(halls).archiveHall(1);
        mvc.perform(post("/admin/halls/1/restore").with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/admin/halls/1"))
                .andExpect(flash().attribute("successMessage", "Зал разархивирован"));
        verify(halls).restoreHall(1);
    }

    @Test
    void hidesArchivedHallActions() throws Exception {
        when(halls.getLayout(1)).thenReturn(AdminTestData.hall(true));
        mvc.perform(get("/admin/halls/1")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Архивный зал")))
                .andExpect(content().string(containsString("Разархивировать зал")))
                .andExpect(content().string(not(containsString("Архивировать зал"))));
        mvc.perform(get("/admin/halls/1/edit")).andExpect(status().isOk())
                .andExpect(content().string(containsString("disabled")))
                .andExpect(content().string(not(containsString(">Сохранить</button>"))));
    }

    @Test
    void locksEditingWhenScreeningsExist() throws Exception {
        when(halls.getLayout(1)).thenReturn(AdminTestData.hall(false, true));
        when(halls.listHalls(false)).thenReturn(List.of(AdminTestData.hall(false, true).hall()));
        mvc.perform(get("/admin/halls")).andExpect(status().isOk())
                .andExpect(content().string(containsString("редактирование недоступно")));
        mvc.perform(get("/admin/halls/1/edit")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Просмотр зала")))
                .andExpect(content().string(containsString("редактирование недоступно")))
                .andExpect(content().string(not(containsString("data-hall-save"))));
    }

    @Test
    void rendersBookingPageAndDetails() throws Exception {
        when(bookings.listBookings(0, 1)).thenReturn(new PageImpl<>(List.of(AdminTestData.booking()),
                PageRequest.of(0, 1), 2));
        when(bookings.getBooking(7)).thenReturn(AdminTestData.booking());
        mvc.perform(get("/admin/bookings").param("size", "1")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Далее")))
                .andExpect(content().string(containsString("/admin/bookings/7")))
                .andExpect(content().string(containsString("01.12.2029 10:00")))
                .andExpect(content().string(not(containsString("<script>bad()</script>"))));
        mvc.perform(get("/admin/bookings/7")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Отменена")))
                .andExpect(content().string(containsString("Отмена &lt;b&gt;пользователем&lt;/b&gt;")));
    }

    @Test
    void rendersEmptyBookingPage() throws Exception {
        when(bookings.listBookings(0, 20)).thenReturn(Page.empty(PageRequest.of(0, 20)));
        mvc.perform(get("/admin/bookings")).andExpect(status().isOk())
                .andExpect(content().string(containsString("На этой странице бронирований нет")))
                .andExpect(content().string(not(containsString("Страница 1 из 0"))));
    }

    @Test
    void rendersNotFoundAndConflictPages() throws Exception {
        when(bookings.getBooking(99)).thenThrow(new BookingNotFoundException(99));
        mvc.perform(get("/admin/bookings/99")).andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Бронирование 99 не найдено")));
        when(halls.updateHall(1, "Зал", List.of(3))).thenThrow(new HallConflictException("Зал архивирован"));
        mvc.perform(post("/admin/halls/1").with(csrf()).param("name", "Зал").param("seatsPerRow", "3"))
                .andExpect(status().isConflict())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .containsOnlyOnce("Зал архивирован"));
    }
}
