package ru.kinobroni.persistence;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class AdminBookingApiTests extends DatabaseTestSupport {

    @Autowired
    private MockMvc mvc;

    @Test
    void showsStoredCancelledBookingThroughApi() throws Exception {
        UUID number = UUID.randomUUID();
        long bookingId = insertReturningId("""
                INSERT INTO bookings(user_id, screening_id, number, status, created_at,
                                     cancelled_at, cancellation_reason, operation_id)
                VALUES (?, ?, ?, 'CANCELLED', '2029-12-01 10:00:00+00',
                        '2029-12-01 11:00:00+00', 'Отмена пользователем', ?) RETURNING id
                """, userId, screeningId, number, UUID.randomUUID());
        jdbc.update("""
                INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                VALUES (?, ?, ?, 300)
                """, bookingId, screeningSeatId, screeningId);

        mvc.perform(get("/api/admin/bookings").param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].number").value(number.toString()));
        mvc.perform(get("/api/admin/bookings/" + bookingId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.totalPrice").value(300))
                .andExpect(jsonPath("$.seats[0].rowNumber").value(1))
                .andExpect(jsonPath("$.seats[0].seatNumber").value(1))
                .andExpect(jsonPath("$.cancellationReason").value("Отмена пользователем"))
                .andExpect(content().string(not(containsString("passwordHash"))));
    }

    @Test
    void translatesRealNotFoundAndPaginationErrors() throws Exception {
        mvc.perform(get("/api/admin/bookings/" + Long.MAX_VALUE)).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/bookings").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/bookings").param("size", "101")).andExpect(status().isBadRequest());
    }
}
