package ru.kinobroni.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.HallService;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@SpringBootTest(properties = "spring.jpa.open-in-view=false")
@Import(PostgresTestConfiguration.class)
@AutoConfigureMockMvc
class AdminScreeningIntegrationTests {

    private static final String API = "/api/admin/screenings";
    private static final String PAGE = "/admin/screenings";
    private static final String START = "2099-01-01T13:00:00+03:00";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private HallService halls;
    @MockitoBean private Clock clock;

    private static final Instant NOW = Instant.parse("2098-01-01T10:00:00Z");

    private long movie;
    private long hall;
    private long actor;

    @BeforeEach
    void seed() {
        when(clock.instant()).thenReturn(NOW);
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
        actor = insertUser("screening-admin", "ADMIN");
        movie =
                id(
                        """
                INSERT INTO movies(title, description, genre, duration_minutes, age_rating)
                VALUES ('Тестовый фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """);
        hall = halls.createHall("Зал для сеансов", List.of(3, 2)).hall().id();
    }

    @Test
    void makesExactlyOneFreePlacePerPhysicalSeatAndListsInOrder() throws Exception {
        long screening = create();
        assertThat(
                        jdbc.queryForList(
                                """
                SELECT ss.seat_id FROM screening_seats ss JOIN seats s ON s.id = ss.seat_id
                WHERE ss.screening_id = ? AND ss.hall_id = ? AND s.hall_id = ?
                  AND ss.current_booking_item_id IS NULL ORDER BY ss.seat_id
                """,
                                Long.class,
                                screening,
                                hall,
                                hall))
                .containsExactlyElementsOf(
                        jdbc.queryForList(
                                "SELECT id FROM seats WHERE hall_id = ? ORDER BY id",
                                Long.class,
                                hall))
                .hasSize(5);
        createApi(hall, "2099-01-01T11:29:59.999999Z", "10")
                .andExpect(status().isConflict())
                .andExpect(
                        jsonPath("$.message").value("В это время в зале уже запланирован сеанс"));
        createApi(hall, "2099-01-01T11:30:00Z", "10").andExpect(status().isCreated());
        long otherHall = halls.createHall("Другой зал", List.of(1)).hall().id();
        createApi(otherHall, START, "0").andExpect(status().isCreated());
        jdbc.update("UPDATE movies SET duration_minutes = 75 WHERE id = ?", movie);
        mvc.perform(get(API + "/" + screening).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endsAt").value("2099-01-01T11:30:00Z"));
        mvc.perform(get(API).with(admin()).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].id").value(screening));
        mvc.perform(get(API + "/9999").with(admin())).andExpect(status().isNotFound());
    }

    @Test
    void rejectsInvalidPriceTimeAndHalls() throws Exception {
        createApi(hall, START, "10.001").andExpect(status().isBadRequest());
        createApi(hall, START, "10000000000").andExpect(status().isBadRequest());
        createApi(hall, "2099-01-01T10:00:00", "10").andExpect(status().isBadRequest());
        createApi(hall, "2099-01-01T10:00:00.0000001Z", "10").andExpect(status().isBadRequest());
        createApi(9999, START, "10").andExpect(status().isNotFound());
        mvc.perform(
                        post(API)
                                .with(admin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload(9999, hall, START, "10")))
                .andExpect(status().isBadRequest());
        long emptyHall = id("INSERT INTO halls(name) VALUES ('Пустой зал') RETURNING id");
        createApi(emptyHall, START, "10").andExpect(status().isConflict());
        halls.archiveHall(hall);
        createApi(hall, START, "10").andExpect(status().isConflict());
        assertThat(count("SELECT count(*) FROM screenings")).isZero();
    }

    @Test
    void rejectsPastAndExactStartThroughApiAndFormWithoutWriting() throws Exception {
        String message = "Начало сеанса должно быть в будущем";
        for (Instant start : List.of(NOW.minusSeconds(60), NOW)) {
            createApi(hall, start.toString(), "10.00")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(message));
            mvc.perform(
                            post(PAGE)
                                    .with(admin())
                                    .with(csrf())
                                    .param("movieId", String.valueOf(movie))
                                    .param("hallId", String.valueOf(hall))
                                    .param("startsAt", start.toString().replace("Z", ""))
                                    .param("price", "10.00"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(containsString(message)));
        }
        assertThat(count("SELECT count(*) FROM screenings")).isZero();
        assertThat(count("SELECT count(*) FROM screening_seats")).isZero();
    }

    @Test
    void displaysSecondsAndMicrosecondsOnScheduleAndDetails() throws Exception {
        String location =
                createApi(hall, "2099-01-01T10:00:20.123456Z", "10.00")
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getHeader("Location");
        for (String page : List.of(PAGE, PAGE + location.substring(location.lastIndexOf('/')))) {
            mvc.perform(get(page).with(admin()))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("01.01.2099 10:00:20.123456")))
                    .andExpect(content().string(containsString("01.01.2099 11:30:20.123456")));
        }
    }

    @Test
    void rollsBackCreationWhenLastSeatCannotBeInserted() throws Exception {
        long seat = id("SELECT max(id) FROM seats WHERE hall_id = ?", hall);
        jdbc.execute(
                "ALTER TABLE screening_seats ADD CONSTRAINT test_reject_seat CHECK (seat_id <> "
                        + seat
                        + ")");
        try {
            createApi(hall, START, "10")
                    .andExpect(status().isInternalServerError())
                    .andExpect(
                            jsonPath("$.message")
                                    .value("Не удалось выполнить операцию, попробуйте позже"));
        } finally {
            jdbc.execute("ALTER TABLE screening_seats DROP CONSTRAINT test_reject_seat");
        }
        assertThat(count("SELECT count(*) FROM screenings")).isZero();
        assertThat(count("SELECT count(*) FROM screening_seats")).isZero();
    }

    @Test
    void createsAndCancelsThroughRenderedPages() throws Exception {
        mvc.perform(get(PAGE + "/new").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Начало (UTC)")))
                .andExpect(content().string(containsString("Тестовый фильм")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(
                        post(PAGE)
                                .with(admin())
                                .with(csrf())
                                .param("movieId", String.valueOf(movie))
                                .param("hallId", String.valueOf(hall))
                                .param("startsAt", "2099-01-01T10:00")
                                .param("price", "12.345"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("с точностью до копейки")));
        String location =
                mvc.perform(
                                post(PAGE)
                                        .with(admin())
                                        .with(csrf())
                                        .param("movieId", String.valueOf(movie))
                                        .param("hallId", String.valueOf(hall))
                                        .param("startsAt", "2099-01-01T10:00")
                                        .param("price", "12.34"))
                        .andExpect(status().is3xxRedirection())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        mvc.perform(get(location).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("01.01.2099 10:00")))
                .andExpect(content().string(containsString("01.01.2099 11:30")))
                .andExpect(content().string(containsString("Отменить сеанс")));
        mvc.perform(post(location + "/cancel").with(admin()).with(csrf()))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(PAGE).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Отменён")));
    }

    @Test
    void enforcesAdminRoleAndCsrf() throws Exception {
        mvc.perform(get(PAGE)).andExpect(redirectedUrlPattern("**/login"));
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        for (String root : List.of(PAGE, API)) {
            mvc.perform(get(root).with(user("viewer").roles("USER")))
                    .andExpect(status().isForbidden());
            for (String path : List.of(root, root + "/1/cancel")) {
                mvc.perform(post(path).with(admin())).andExpect(status().isForbidden());
                mvc.perform(post(path).with(user("viewer").roles("USER")).with(csrf()))
                        .andExpect(status().isForbidden());
            }
        }
        mvc.perform(post(API + "/1/cancel").with(csrf())).andExpect(status().isUnauthorized());
    }

    @Test
    void cancelsBookingsPreservesHistoryAndNotifiesEachAffectedUserOnce() throws Exception {
        long screening = create();
        List<Long> seats = placeIds(screening);
        long first = insertUser("first-viewer", "USER");
        long second = insertUser("second-viewer", "USER");
        long unaffected = insertUser("unaffected-viewer", "USER");
        booking(screening, first, seats.get(0), true);
        booking(screening, first, seats.get(1), true);
        booking(screening, second, seats.get(2), true);
        long old = booking(screening, unaffected, seats.get(3), false);
        var before = jdbc.queryForMap("SELECT * FROM bookings WHERE id = ?", old);
        var history = jdbc.queryForList("SELECT * FROM booking_items ORDER BY id");

        cancel(screening).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM bookings WHERE status = 'ACTIVE'")).isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM bookings WHERE cancellation_reason = 'Сеанс отменён кинотеатром'"
                                        + " AND cancelled_at = (SELECT created_at FROM audit_events)"))
                .isEqualTo(3);
        assertThat(jdbc.queryForMap("SELECT * FROM bookings WHERE id = ?", old)).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT * FROM booking_items ORDER BY id")).isEqualTo(history);
        assertThat(
                        count(
                                "SELECT count(*) FROM screening_seats WHERE current_booking_item_id IS NOT NULL"))
                .isZero();
        assertThat(
                        jdbc.queryForList(
                                "SELECT user_id FROM notifications WHERE read_at IS NULL ORDER BY user_id",
                                Long.class))
                .containsExactly(first, second);
        assertThat(
                        count(
                                "SELECT count(*) FROM audit_events WHERE actor_id = ? AND entity_id = ?"
                                        + " AND entity_type = 'SCREENING' AND action = 'SCREENING_CANCELLED'",
                                actor,
                                screening))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT status FROM screenings WHERE id = ?",
                                String.class,
                                screening))
                .isEqualTo("CANCELLED");
        var notices = jdbc.queryForList("SELECT * FROM notifications ORDER BY id");
        var audit = jdbc.queryForList("SELECT * FROM audit_events");
        var bookings = jdbc.queryForList("SELECT * FROM bookings ORDER BY id");
        moveToPast(screening);
        cancel(screening).andExpect(status().isNoContent());
        assertThat(jdbc.queryForList("SELECT * FROM notifications ORDER BY id")).isEqualTo(notices);
        assertThat(jdbc.queryForList("SELECT * FROM audit_events")).isEqualTo(audit);
        assertThat(jdbc.queryForList("SELECT * FROM bookings ORDER BY id")).isEqualTo(bookings);
    }

    @Test
    void cancellationSucceedsWhenBookingClockWasAhead() throws Exception {
        long screening = create();
        long viewer = insertUser("viewer-with-clock-skew", "USER");
        long booking = booking(screening, viewer, placeIds(screening).getFirst(), true);
        jdbc.update(
                "UPDATE bookings SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(NOW.plusSeconds(5)),
                booking);

        cancel(screening).andExpect(status().isNoContent());

        assertThat(
                        count(
                                "SELECT count(*) FROM bookings WHERE id = ? AND status = 'CANCELLED' AND cancelled_at = created_at",
                                booking))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM screenings WHERE id = ? AND status = 'CANCELLED'",
                                screening))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM screening_seats WHERE current_booking_item_id IS NOT NULL"))
                .isZero();
        assertThat(
                        count(
                                "SELECT count(*) FROM notifications WHERE user_id = ? AND created_at = ?",
                                viewer,
                                java.sql.Timestamp.from(NOW)))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM audit_events WHERE entity_id = ? AND created_at = ?",
                                screening,
                                java.sql.Timestamp.from(NOW)))
                .isEqualTo(1);
    }

    @Test
    void refusesToCancelStartedScreening() throws Exception {
        long screening = create();
        moveToPast(screening);
        cancel(screening).andExpect(status().isConflict());
        assertThat(count("SELECT count(*) FROM screenings WHERE status = 'SCHEDULED'"))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM audit_events")).isZero();
    }

    @Test
    void rollsBackWholeCancellationWhenAuditCannotBeWritten() throws Exception {
        long screening = create();
        long seat = placeIds(screening).getFirst();
        booking(screening, insertUser("active-viewer", "USER"), seat, true);
        jdbc.execute(
                "ALTER TABLE audit_events ADD CONSTRAINT test_reject_audit CHECK (action <> 'SCREENING_CANCELLED')");
        try {
            cancel(screening).andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("ALTER TABLE audit_events DROP CONSTRAINT test_reject_audit");
        }
        assertThat(count("SELECT count(*) FROM screenings WHERE status = 'SCHEDULED'"))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM bookings WHERE status = 'ACTIVE' AND cancelled_at IS NULL"
                                        + " AND cancellation_reason IS NULL"))
                .isEqualTo(1);
        assertThat(
                        count(
                                "SELECT count(*) FROM screening_seats WHERE current_booking_item_id IS NOT NULL AND id = ?",
                                seat))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM notifications")).isZero();
        assertThat(count("SELECT count(*) FROM audit_events")).isZero();
    }

    private long create() throws Exception {
        String location =
                createApi(hall, START, "123.45")
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.startsAt").value("2099-01-01T10:00:00Z"))
                        .andExpect(jsonPath("$.endsAt").value("2099-01-01T11:30:00Z"))
                        .andExpect(jsonPath("$.price").value(123.45))
                        .andExpect(jsonPath("$.status").value("SCHEDULED"))
                        .andReturn()
                        .getResponse()
                        .getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private ResultActions createApi(long hallId, String start, String price) throws Exception {
        return mvc.perform(
                post(API)
                        .with(admin())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(movie, hallId, start, price)));
    }

    private static String payload(long movie, long hall, String start, String price) {
        return """
                {"movieId":%d,"hallId":%d,"startsAt":"%s","price":%s}
                """
                .formatted(movie, hall, start, price);
    }

    private ResultActions cancel(long screening) throws Exception {
        return mvc.perform(post(API + "/" + screening + "/cancel").with(admin()).with(csrf()));
    }

    private static RequestPostProcessor admin() {
        return user("screening-admin").roles("ADMIN");
    }

    private long insertUser(String login, String role) {
        return id(
                """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES (?, 'fixture', ?, now()) RETURNING id
                """,
                login,
                role);
    }

    private List<Long> placeIds(long screening) {
        return jdbc.queryForList(
                "SELECT id FROM screening_seats WHERE screening_id = ? ORDER BY id",
                Long.class,
                screening);
    }

    private long booking(long screening, long user, long place, boolean active) {
        long booking =
                id(
                        """
                INSERT INTO bookings(user_id, screening_id, number, status, created_at, operation_id)
                VALUES (?, ?, ?, 'ACTIVE', now() - interval '1 day', ?) RETURNING id
                """,
                        user,
                        screening,
                        UUID.randomUUID(),
                        UUID.randomUUID());
        long item =
                id(
                        """
                INSERT INTO booking_items(booking_id, screening_id, screening_seat_id, price)
                VALUES (?, ?, ?, 123.45) RETURNING id
                """,
                        booking,
                        screening,
                        place);
        if (active) {
            jdbc.update(
                    "UPDATE screening_seats SET current_booking_item_id = ? WHERE id = ?",
                    item,
                    place);
        } else {
            jdbc.update(
                    """
                    UPDATE bookings SET status = 'CANCELLED', cancelled_at = created_at,
                        cancellation_reason = 'Отмена пользователем' WHERE id = ?
                    """,
                    booking);
        }
        return booking;
    }

    private void moveToPast(long screening) {
        jdbc.update(
                """
                UPDATE screenings SET starts_at = '2000-01-01T10:00:00Z', ends_at = '2000-01-01T11:30:00Z'
                WHERE id = ?
                """,
                screening);
    }

    private long count(String sql, Object... args) {
        return id(sql, args);
    }

    private long id(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
