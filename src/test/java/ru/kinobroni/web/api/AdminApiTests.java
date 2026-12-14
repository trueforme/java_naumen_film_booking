package ru.kinobroni.web.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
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

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

@WebMvcTest({AdminHallApiController.class, AdminBookingApiController.class})
@Import({AdminSecurityConfiguration.class, AdminApiAdvice.class})
@WithMockUser(roles = "ADMIN")
class AdminApiTests {

    @Autowired private MockMvc mvc;

    @MockitoBean private HallService halls;

    @MockitoBean private BookingQueryService bookings;

    @Test
    void listsAndReadsHalls() throws Exception {
        when(halls.listHalls(true)).thenReturn(List.of(AdminTestData.hall(true).hall()));
        when(halls.getLayout(1)).thenReturn(AdminTestData.hall(true));
        mvc.perform(get("/api/admin/halls").param("includeArchived", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].archived").value(true));
        mvc.perform(get("/api/admin/halls/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].seats.length()").value(2));
    }

    @Test
    void createsHallWithLocation() throws Exception {
        when(halls.createHall("Зал", List.of(2, 1))).thenReturn(AdminTestData.hall(false));
        mvc.perform(
                        post("/api/admin/halls")
                                .with(csrf().asHeader())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"name":"Зал","seatsPerRow":[2,1]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/admin/halls/1"))
                .andExpect(jsonPath("$.hall.id").value(1));
    }

    @Test
    void updatesArchivesAndRestoresHall() throws Exception {
        when(halls.updateHall(1, "Зал", List.of(2, 1))).thenReturn(AdminTestData.hall(false));
        mvc.perform(
                        put("/api/admin/halls/1")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Зал\",\"seatsPerRow\":[2,1]}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/halls/1").with(csrf())).andExpect(status().isNoContent());
        verify(halls).archiveHall(1);
        when(halls.restoreHall(1)).thenReturn(AdminTestData.hall(false).hall());
        mvc.perform(post("/api/admin/halls/1/restore").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{\"name\":\"Зал\",\"seatsPerRow\":[1.5]}"})
    void rejectsMalformedBodyAndFractionalSeatCounts(String body) throws Exception {
        mvc.perform(
                        post("/api/admin/halls")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        verifyNoInteractions(halls);
    }

    @Test
    void rejectsUnsupportedContentType() throws Exception {
        mvc.perform(
                        post("/api/admin/halls")
                                .with(csrf())
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("{\"name\":\"Зал\",\"seatsPerRow\":[1]}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
        verifyNoInteractions(halls);
    }

    @Test
    void returnsValidationAndConflictErrors() throws Exception {
        when(halls.createHall("", List.of(1)))
                .thenThrow(new InputValidationException("Укажите название зала"));
        mvc.perform(
                        post("/api/admin/halls")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"\",\"seatsPerRow\":[1]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Укажите название зала"));
        when(halls.updateHall(1, "Зал", List.of(1)))
                .thenThrow(new HallConflictException("Зал архивирован"));
        mvc.perform(
                        put("/api/admin/halls/1")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Зал\",\"seatsPerRow\":[1]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Зал архивирован"));
    }

    @Test
    void readsBookingPageAndDetails() throws Exception {
        when(bookings.listBookings(0, 20))
                .thenReturn(
                        new PageImpl<>(List.of(AdminTestData.booking()), PageRequest.of(0, 20), 1));
        when(bookings.getBooking(7)).thenReturn(AdminTestData.booking());
        mvc.perform(get("/api/admin/bookings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(7))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.number").value(0));
        mvc.perform(get("/api/admin/bookings/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats[0].price").value(300))
                .andExpect(jsonPath("$.user.login").value("viewer"))
                .andExpect(content().string(not(containsString("passwordHash"))));
    }

    @Test
    void returnsNotFoundAndBadParameters() throws Exception {
        when(bookings.getBooking(99)).thenThrow(new BookingNotFoundException(99));
        mvc.perform(get("/api/admin/bookings/99")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/bookings").param("page", "wrong"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Некорректные параметры запроса"));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logsOnlyOperationAndSqlstateForUnexpectedDatabaseFailure(CapturedOutput output)
            throws Exception {
        String marker = UUID.randomUUID().toString();
        when(bookings.getBooking(7))
                .thenThrow(
                        new DataAccessResourceFailureException(
                                marker, new SQLException(marker, "08006")));
        mvc.perform(get("/api/admin/bookings/7"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(
                        jsonPath("$.message")
                                .value("Не удалось выполнить операцию, попробуйте позже"))
                .andExpect(content().string(not(containsString(marker))));
        org.assertj.core.api.Assertions.assertThat(output.getOut())
                .contains("AdminBookingApiController.get", "SQLSTATE=08006")
                .doesNotContain(marker, "java.sql.SQLException");
    }
}
