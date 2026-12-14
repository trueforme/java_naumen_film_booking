package ru.kinobroni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.AccountBookingService;
import ru.kinobroni.service.BookingService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.MovieCatalogService;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.LongStream;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfiguration.class)
class BookingTomcatTests {

    private static final String VIEWER = "viewer";
    private static final String PASSWORD = "booking test password";
    private static final String SEATS = "/screenings/1/seats";
    private static final int CAPACITY = 10_000;

    @LocalServerPort private int port;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;
    @Autowired private AccountBookingService account;
    @MockitoSpyBean private BookingService bookings;
    @MockitoSpyBean private MovieCatalogService catalog;

    private HttpClient client;

    @BeforeEach
    void setup() {
        client =
                HttpClient.newBuilder()
                        .cookieHandler(new CookieManager())
                        .connectTimeout(Duration.ofSeconds(5))
                        .build();
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
        jdbc.update(
                "insert into users(login, password_hash, role, registered_at) values (?, ?, 'USER', now())",
                VIEWER,
                passwords.encode(PASSWORD));
        jdbc.execute(
                """
                insert into movies(title, description, genre, duration_minutes, age_rating, published)
                values ('Фильм', 'Описание', 'Драма', 90, 12, true);
                insert into halls(name) values ('Зал');
                insert into screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                values (1, 1, now() + interval '1 day', now() + interval '1 day 90 minutes', 120.50, 'SCHEDULED');
                """);
    }

    @Test
    void rejectsTruncatedAndMalformedFormsBeforeCallingBookingService() throws Exception {
        addSeats(1, 2);
        login();
        String validPrefix = formPrefix(UUID.randomUUID()) + "&screeningSeatId=1";
        assertThat(
                        post(
                                        SEATS,
                                        validPrefix
                                                + "&ignored=x".repeat(CAPACITY - 1)
                                                + "&screeningSeatId=2")
                                .statusCode())
                .isEqualTo(400);
        assertThat(post(SEATS, validPrefix + "&screeningSeatId=%ZZ").statusCode()).isEqualTo(400);
        verify(bookings, never())
                .create(anyString(), anyLong(), anyList(), any(UUID.class), anyLong());
        assertNoBooking();
    }

    @Test
    void acceptsEverySeatThroughTomcatAndPreservesTotalsAndDetailsAfterCancellation()
            throws Exception {
        addSeats(100, 100);
        login();
        StringBuilder form = new StringBuilder(formPrefix(UUID.randomUUID()));
        LongStream.rangeClosed(1, CAPACITY)
                .forEach(id -> form.append("&screeningSeatId=").append(id));
        prepareWriteCounter();
        try {
            var response = post(SEATS, form.toString());
            assertThat(response.statusCode()).isEqualTo(303);
            String bookingPath = response.headers().firstValue("location").orElseThrow();
            long id = Long.parseLong(bookingPath.substring(bookingPath.lastIndexOf('/') + 1));
            assertThat(count("select count(*) from bookings")).isEqualTo(1);
            assertThat(count("select count(*) from booking_items")).isEqualTo(CAPACITY);
            assertThat(
                            count(
                                    """
                    select count(*) from screening_seats ss join booking_items i on i.id = ss.current_booking_item_id
                    where i.screening_seat_id = ss.id and i.screening_id = ss.screening_id and i.price = 120.50
                    """))
                    .isEqualTo(CAPACITY);
            assertThat(
                            jdbc.queryForList(
                                    "select operation || ':' || count(*) from booking_test_writes group by operation order by operation",
                                    String.class))
                    .containsExactly("INSERT:10", "UPDATE:10");
            jdbc.update("update screenings set price = 999 where id = 1");
            assertSummary(id, false);
            assertDetails(id);
            bookings.cancel(VIEWER, id);
            assertThat(
                            count(
                                    "select count(*) from screening_seats where current_booking_item_id is not null"))
                    .isZero();
            assertSummary(id, true);
            assertDetails(id);
            String list = get("/account/bookings").body();
            assertThat(list)
                    .contains(">10000</td>", "Отменена пользователем")
                    .doesNotContain("Ряд 100");
        } finally {
            jdbc.execute(
                    """
                    drop trigger count_item_inserts on booking_items;
                    drop trigger count_seat_updates on screening_seats;
                    drop function count_booking_write();
                    drop table booking_test_writes;
                    """);
        }
    }

    @Test
    void oversizedSelectionLeavesDatabaseUnchanged() {
        var oversized = LongStream.rangeClosed(1, CAPACITY + 1).boxed().toList();
        assertThatThrownBy(() -> bookings.create(VIEWER, 1, oversized, UUID.randomUUID(), 0L))
                .isInstanceOf(InputValidationException.class);
        assertNoBooking();
    }

    @Test
    void rollsBackAssignmentsAndPositionsFromEarlierBatchesWhenLaterWriteFails() {
        addSeats(11, 100);
        jdbc.execute(
                """
                create function fail_second_booking_batch() returns trigger language plpgsql as $$
                begin
                    if exists (select from screening_seats where current_booking_item_id is not null) then
                        raise exception 'test: failure after first assignment batch';
                    end if;
                    return null;
                end $$;
                create trigger fail_second_booking_batch before insert on booking_items
                for each statement execute function fail_second_booking_batch();
                """);
        try {
            List<Long> selected = LongStream.rangeClosed(1, 1100).boxed().toList();
            assertThatThrownBy(() -> bookings.create(VIEWER, 1, selected, UUID.randomUUID(), 0L))
                    .isInstanceOf(DataAccessException.class)
                    .hasStackTraceContaining("failure after first assignment batch");
            assertNoBooking();
        } finally {
            jdbc.execute(
                    "drop trigger fail_second_booking_batch on booking_items; drop function fail_second_booking_batch()");
        }
    }

    @Test
    void servesOnlyAggregateMonitoringMetricsToAdmins() throws Exception {
        String monitoring = "/admin/monitoring";
        var views =
                List.of(
                        "",
                        "?resource=monitoring.css",
                        "?action=clear_counter&counter=http",
                        "?part=sessions",
                        "?format=html");
        var alternatives =
                List.of("/monitoring", "/monitoring?format=prometheus", "/actuator/monitoring");
        for (String view : views) {
            var response = get(monitoring + view);
            assertThat(response.statusCode()).isEqualTo(302);
            assertThat(response.headers().firstValue("location"))
                    .hasValueSatisfying(url -> assertThat(url).endsWith("/login"));
        }
        assertMonitoringAlternativesAreMissing(alternatives);

        login();
        var user = client;
        for (String view : views) {
            assertThat(get(monitoring + view).statusCode()).isEqualTo(403);
        }
        assertMonitoringAlternativesAreMissing(alternatives);

        String admin = UUID.randomUUID().toString();
        String password = UUID.randomUUID().toString();
        jdbc.update(
                "insert into users(login, password_hash, role, registered_at) values (?, ?, 'ADMIN', now())",
                admin,
                passwords.encode(password));
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        assertThat(
                        post(
                                        "/login",
                                        "username="
                                                + admin
                                                + "&password="
                                                + password
                                                + "&_csrf="
                                                + csrf("/login"))
                                .statusCode())
                .isEqualTo(302);
        assertMonitoringAlternativesAreMissing(alternatives);
        for (String view : views.subList(1, views.size())) {
            assertThat(get(monitoring + view).statusCode()).isEqualTo(400);
        }
        assertThat(post(monitoring, "").statusCode()).isEqualTo(403);
        assertThat(get(monitoring + "/").statusCode()).isEqualTo(404);

        var adminClient = client;
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        var guest = client;
        String failedLoginForm =
                "username="
                        + VIEWER
                        + "&password="
                        + UUID.randomUUID()
                        + "&_csrf="
                        + csrf("/login");
        client = adminClient;
        String before = monitoringReport();
        assertThat(metric(monitoringReport(), "http_hits_count"))
                .isEqualTo(metric(before, "http_hits_count"));

        client = guest;
        var failure = post("/login", failedLoginForm);
        assertThat(failure.statusCode()).isEqualTo(302);
        assertThat(failure.headers().firstValue("location"))
                .hasValueSatisfying(url -> assertThat(url).endsWith("/login?error"));
        client = adminClient;
        String afterLogin = monitoringReport();
        assertThat(metric(afterLogin, "http_hits_count"))
                .isEqualTo(metric(before, "http_hits_count") + 1);

        client = user;
        assertThat(get("/admin").statusCode()).isEqualTo(403);
        client = adminClient;
        String afterDenial = monitoringReport();
        assertThat(metric(afterDenial, "http_hits_count"))
                .isEqualTo(metric(afterLogin, "http_hits_count") + 1);
        assertThat(metric(afterDenial, "http_errors_count"))
                .isEqualTo(metric(afterLogin, "http_errors_count") + 1);

        assertThat(get("/movies").statusCode()).isEqualTo(200);
        String afterMovies = monitoringReport();
        assertThat(metric(afterMovies, "http_hits_count"))
                .isEqualTo(metric(afterDenial, "http_hits_count") + 1);
        assertThat(metric(afterMovies, "sql_hits_count"))
                .isGreaterThan(metric(afterDenial, "sql_hits_count"));
        assertThat(afterMovies)
                .contains("javamelody_memory_used_bytes ")
                .doesNotContain(admin, password);

        String marker = UUID.randomUUID().toString();
        doThrow(new IllegalStateException(marker)).when(catalog).list(0);
        var errorResponse = get("/movies");
        assertThat(errorResponse.statusCode()).isEqualTo(500);
        assertThat(errorResponse.body()).doesNotContain(marker);
        String afterFailure = monitoringReport();
        assertThat(metric(afterFailure, "http_errors_count"))
                .isEqualTo(metric(afterMovies, "http_errors_count") + 1);
        assertThat(afterFailure).doesNotContain(marker);
    }

    private String monitoringReport() throws Exception {
        var metrics = get("/admin/monitoring");
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.headers().firstValue("content-type"))
                .hasValueSatisfying(type -> assertThat(type).startsWith("text/plain"));
        return metrics.body();
    }

    private long metric(String report, String name) {
        var matcher = Pattern.compile("(?m)^javamelody_" + name + " (\\d+)$").matcher(report);
        assertThat(matcher.find()).as(name).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private void assertMonitoringAlternativesAreMissing(List<String> paths) throws Exception {
        for (String path : paths) {
            assertThat(get(path).statusCode()).as(path).isEqualTo(404);
        }
    }

    private void prepareWriteCounter() {
        jdbc.execute(
                """
                create table booking_test_writes (operation text not null);
                create function count_booking_write() returns trigger language plpgsql as $$
                begin
                    insert into booking_test_writes values (TG_OP);
                    return null;
                end $$;
                create trigger count_item_inserts after insert on booking_items
                for each statement execute function count_booking_write();
                create trigger count_seat_updates after update on screening_seats
                for each statement execute function count_booking_write();
                """);
    }

    private void assertSummary(long id, boolean cancelled) {
        var summary = account.list(VIEWER, 0).getContent().getFirst();
        assertThat(summary.id()).isEqualTo(id);
        assertThat(summary.seatCount()).isEqualTo(CAPACITY);
        assertThat(summary.totalPrice()).isEqualByComparingTo("1205000.00");
        assertThat(summary.cancelled()).isEqualTo(cancelled);
    }

    private void assertDetails(long id) {
        var details = account.get(VIEWER, id);
        assertThat(details.places()).hasSize(CAPACITY);
        assertThat(details.places().getFirst().row()).isEqualTo(1);
        assertThat(details.places().getLast().row()).isEqualTo(100);
        assertThat(details.places().getLast().number()).isEqualTo(100);
        assertThat(details.totalPrice()).isEqualByComparingTo("1205000.00");
    }

    private void addSeats(int rows, int seatsPerRow) {
        jdbc.update(
                """
                insert into seats(hall_id, row_number, seat_number)
                select 1, r, s from generate_series(1, ?) r cross join generate_series(1, ?) s order by r, s
                """,
                rows,
                seatsPerRow);
        jdbc.update(
                "insert into screening_seats(screening_id, seat_id, hall_id) select 1, id, hall_id from seats order by id");
    }

    private void assertNoBooking() {
        assertThat(count("select count(*) from bookings")).isZero();
        assertThat(count("select count(*) from booking_items")).isZero();
        assertThat(
                        count(
                                "select count(*) from screening_seats where current_booking_item_id is not null"))
                .isZero();
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private void login() throws Exception {
        assertThat(
                        post(
                                        "/login",
                                        "username="
                                                + VIEWER
                                                + "&password="
                                                + encode(PASSWORD)
                                                + "&_csrf="
                                                + csrf("/login"))
                                .statusCode())
                .isEqualTo(302);
    }

    private String formPrefix(UUID key) throws Exception {
        return "operationId=" + key + "&expectedVersion=0&_csrf=" + csrf(SEATS);
    }

    private String csrf(String page) throws Exception {
        var response = get(page);
        assertThat(response.statusCode()).isEqualTo(200);
        var matcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(response.body());
        assertThat(matcher.find()).isTrue();
        return encode(matcher.group(1));
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String form) throws Exception {
        return client.send(
                request(path)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30));
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
