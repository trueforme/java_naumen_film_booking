package ru.kinobroni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.AccountBookingService;
import ru.kinobroni.service.AdminScreeningService;
import ru.kinobroni.service.BookingConflictException;
import ru.kinobroni.service.BookingService;
import ru.kinobroni.service.HallService;
import ru.kinobroni.service.InputValidationException;
import ru.kinobroni.service.ScreeningCancellationService;
import ru.kinobroni.service.ScreeningConflictException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class BookingIntegrationTests {

    private static final Instant START = Instant.parse("2030-01-01T12:00:00Z");
    private static final String PASSWORD = "booking test password";
    private static final String VIEWER = "viewer";
    private static final String OTHER = "other";
    private static final String ADMIN = "admin";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private PasswordEncoder passwords;
    @Autowired private BookingService bookings;
    @Autowired private AdminScreeningService screenings;
    @Autowired private HallService halls;
    @Autowired private AccountBookingService account;
    @Autowired private ScreeningCancellationService cancellation;
    @Autowired private TransactionTemplate transactions;
    @MockitoBean private Clock clock;

    private Show show;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(START.minusSeconds(3600));
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
        String hash = passwords.encode(PASSWORD);
        jdbc.update(
                """
                insert into users(login, password_hash, role, registered_at)
                values ('viewer', ?, 'USER', now()), ('other', ?, 'USER', now()), ('admin', ?, 'ADMIN', now())
                """,
                hash,
                hash,
                hash);
        show = createShow(START, START.plusSeconds(5400), true);
    }

    @Test
    void guestSeesLayoutAndReturnsAfterLoginThenBooksAllSevenPlaces() throws Exception {
        String path = show.path();
        mvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ряд 1")))
                .andExpect(content().string(containsString("Место 7 — свободно")))
                .andExpect(content().string(not(containsString("name=\"screeningSeatId\""))));
        var loginRequest =
                mvc.perform(get(path + "/select").param("next", "https://example.com"))
                        .andExpect(redirectedUrl("http://localhost/login"))
                        .andReturn()
                        .getRequest();
        var session = (MockHttpSession) loginRequest.getSession(false);
        var login =
                mvc.perform(
                                post("/login")
                                        .session(session)
                                        .with(csrf())
                                        .param("username", VIEWER)
                                        .param("password", PASSWORD))
                        .andExpect(status().is3xxRedirection())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        assertThat(login).startsWith("http://localhost" + path + "/select?");
        mvc.perform(get(login).session(session)).andExpect(redirectedUrl(path));
        mvc.perform(get(path).session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"screeningSeatId\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        var bookingPath =
                mvc.perform(
                                post(path)
                                        .session(session)
                                        .with(csrf())
                                        .param("expectedVersion", "0")
                                        .param("operationId", UUID.randomUUID().toString())
                                        .param(
                                                "screeningSeatId",
                                                show.places().stream()
                                                        .map(Object::toString)
                                                        .toArray(String[]::new)))
                        .andExpect(status().isSeeOther())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        assertThat(bookingPath).startsWith("/account/bookings/");
        long id = Long.parseLong(bookingPath.substring(bookingPath.lastIndexOf('/') + 1));
        assertThat(account.get(VIEWER, id).places()).hasSize(7);
        mvc.perform(get(bookingPath).session(session))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                account.get(VIEWER, id).number().toString())));
    }

    @Test
    void validatesSubmissionsAndCsrfAndRefreshesConflictedLayout() throws Exception {
        long taken = show.places().getFirst();
        long free = show.places().getLast();
        UUID key = UUID.randomUUID();
        create(VIEWER, show, List.of(taken), key);
        var foreign = createShow(START, START.plusSeconds(3600), true).places().getFirst();

        mvc.perform(post(show.path()).with(user(OTHER))).andExpect(status().isForbidden());
        mvc.perform(post(show.path()).with(csrf())).andExpect(status().is3xxRedirection());
        mvc.perform(
                        post(show.path())
                                .with(user(OTHER))
                                .with(csrf())
                                .param("expectedVersion", "0")
                                .param("operationId", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());
        for (String[] places :
                List.of(new String[] {"" + taken, "" + taken}, new String[] {"" + foreign})) {
            mvc.perform(
                            post(show.path())
                                    .with(user(OTHER))
                                    .with(csrf())
                                    .param("expectedVersion", "0")
                                    .param("operationId", UUID.randomUUID().toString())
                                    .param("screeningSeatId", places))
                    .andExpect(status().isBadRequest());
        }
        UUID rejected = UUID.randomUUID();
        mvc.perform(
                        post(show.path())
                                .with(user(OTHER))
                                .with(csrf())
                                .param("expectedVersion", "0")
                                .param("operationId", rejected.toString())
                                .param("screeningSeatId", "" + taken, "" + free))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Место 1 — занято")))
                .andExpect(content().string(not(containsString(rejected.toString()))));
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from booking_items", Integer.class))
                .isEqualTo(1);
        assertThat(assignment(free)).isNull();
    }

    @Test
    void keepsSnapshotAndOwnerHistoryAndDoesNotReleaseRebookedPlace() throws Exception {
        long place = show.places().getFirst();
        UUID key = UUID.randomUUID();
        long id = create(VIEWER, show, List.of(place), key);
        String path = "/account/bookings/" + id;
        jdbc.update("update screenings set price = 999 where id = ?", show.id());
        assertThat(account.get(VIEWER, id).totalPrice()).isEqualByComparingTo("120.50");
        mvc.perform(get(path).with(user(OTHER))).andExpect(status().isNotFound());
        mvc.perform(post(path + "/cancel").with(user(OTHER)).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post(path + "/cancel").with(user(VIEWER))).andExpect(status().isForbidden());
        mvc.perform(post(path + "/cancel").with(user(VIEWER)).with(csrf()))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(path));
        assertThat(assignment(place)).isNull();
        long following = create(OTHER, show, List.of(place), key);
        assertThat(following).isNotEqualTo(id);
        Long newAssignment = assignment(place);
        assertThat(newAssignment).isNotNull();
        bookings.cancel(VIEWER, id);
        assertThat(assignment(place)).isEqualTo(newAssignment);
        jdbc.update("update movies set published = false");
        mvc.perform(get(show.path())).andExpect(status().isNotFound());
        mvc.perform(get("/screenings/999999/seats")).andExpect(status().isNotFound());
        mvc.perform(get(path).with(user(VIEWER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Отменена пользователем")));
        mvc.perform(get("/account/bookings").with(user(VIEWER)))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                account.get(VIEWER, id).number().toString())))
                .andExpect(
                        content()
                                .string(
                                        not(
                                                containsString(
                                                        account.get(OTHER, following)
                                                                .number()
                                                                .toString()))));
        assertThat(account.get(VIEWER, id).places()).hasSize(1);
        assertThat(create(VIEWER, show, List.of(place), key)).isEqualTo(id);
    }

    @Test
    void showsPreciseStartTimeInUtcOnLayoutAndInBookingHistory() throws Exception {
        Instant preciseStart = Instant.parse("2030-01-01T12:00:17.123456Z");
        var preciseShow = createShow(preciseStart, preciseStart.plusSeconds(5400), true);
        long id =
                create(
                        VIEWER,
                        preciseShow,
                        List.of(preciseShow.places().getFirst()),
                        UUID.randomUUID());
        for (String page :
                List.of(preciseShow.path(), "/account/bookings", "/account/bookings/" + id)) {
            mvc.perform(get(page).with(user(VIEWER)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("01.01.2030 12:00:17.123456")))
                    .andExpect(content().string(containsString("UTC")));
        }
    }

    @Test
    void replayComparesSetAndRemainsValidAfterClosing() {
        long first = show.places().getFirst();
        long last = show.places().getLast();
        UUID key = UUID.randomUUID();
        long id = create(VIEWER, show, List.of(first, last), key);
        when(clock.instant()).thenReturn(START.plusSeconds(1200));
        assertThat(create(VIEWER, show, List.of(last, first), key)).isEqualTo(id);
        assertThatThrownBy(() -> create(VIEWER, show, List.of(first), key))
                .isInstanceOf(BookingConflictException.class);
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void acceptsBookingAtStartAndBeforeMinuteTwentyButNotAtTheCutoffOrAtShortFilmEnd()
            throws Exception {
        var shortShow = createShow(START, START.plusSeconds(600), true);
        when(clock.instant()).thenReturn(START);
        long id = create(VIEWER, show, List.of(show.places().getFirst()), UUID.randomUUID());
        mvc.perform(post("/account/bookings/" + id + "/cancel").with(user(VIEWER)).with(csrf()))
                .andExpect(status().isConflict());
        when(clock.instant()).thenReturn(START.plusSeconds(599));
        create(VIEWER, shortShow, List.of(shortShow.places().getFirst()), UUID.randomUUID());
        when(clock.instant()).thenReturn(START.plusSeconds(600));
        assertClosed(shortShow);
        when(clock.instant()).thenReturn(START.plusSeconds(1199));
        create(VIEWER, show, List.of(show.places().get(1)), UUID.randomUUID());
        when(clock.instant()).thenReturn(START.plusSeconds(1200));
        assertClosed(show);
    }

    @Test
    void concurrentRequestsForOnePlaceHaveExactlyOneWinner() throws Exception {
        var place = List.of(show.places().getFirst());
        Race<Long, Long> result =
                race(
                        () -> create(VIEWER, show, place, UUID.randomUUID()),
                        () -> create(OTHER, show, place, UUID.randomUUID()));
        assertThat(result.first()).isPositive();
        assertConflict(result.second(), "уже заняты");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void concurrentSameKeyReplaysOnSameScreeningButConflictsOnDifferentScreenings()
            throws Exception {
        var firstPlace = List.of(show.places().getFirst());
        var secondPlace = List.of(show.places().getLast());
        var otherShow = createShow(START, START.plusSeconds(3600), true);
        UUID replayKey = UUID.randomUUID();
        var replay =
                race(
                        () -> create(VIEWER, show, firstPlace, replayKey),
                        () -> create(VIEWER, show, firstPlace, replayKey));
        assertThat(replay.second().get(10, TimeUnit.SECONDS)).isEqualTo(replay.first());
        UUID conflictKey = UUID.randomUUID();
        var conflict =
                race(
                        () -> create(VIEWER, show, secondPlace, conflictKey),
                        () ->
                                create(
                                        VIEWER,
                                        otherShow,
                                        List.of(otherShow.places().getFirst()),
                                        conflictKey));
        assertThat(conflict.first()).isPositive();
        assertConflict(conflict.second(), "другой заявки");
        assertThat(assignment(otherShow.places().getFirst())).isNull();
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void adminCancelsFirstAndWaitingRequestCannotBook() throws Exception {
        var result =
                race(
                        () -> {
                            cancellation.cancel(show.id(), ADMIN);
                            return null;
                        },
                        () ->
                                create(
                                        VIEWER,
                                        show,
                                        List.of(show.places().getFirst()),
                                        UUID.randomUUID()));
        assertConflict(result.second(), "Сеанс больше недоступен");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class)).isZero();
        mvc.perform(get(show.path()).with(user(VIEWER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Сеанс отменён")))
                .andExpect(content().string(not(containsString("Подтвердить бронь"))));
    }

    @Test
    void bookingCommitsFirstAndWaitingAdminCancelsIt() throws Exception {
        long place = show.places().getFirst();
        var result =
                race(
                        () -> create(VIEWER, show, List.of(place), UUID.randomUUID()),
                        () -> {
                            cancellation.cancel(show.id(), ADMIN);
                            return null;
                        });
        result.second().get(10, TimeUnit.SECONDS);
        var booking = account.get(VIEWER, result.first());
        assertThat(booking.cancelled()).isTrue();
        assertThat(booking.cancellationReason()).isEqualTo("Сеанс отменён кинотеатром");
        assertThat(booking.places()).hasSize(1);
        assertThat(assignment(place)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from notifications", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void bookingCommitsFirstAndWaitingEditCannotReplaceItsSeats() {
        long target = halls.createHall("Другой зал", List.of(2)).hall().id();
        long place = show.places().getFirst();
        var result =
                race(
                        () -> create(VIEWER, show, List.of(place), UUID.randomUUID()),
                        () ->
                                screenings.update(
                                        show.id(), target, START, BigDecimal.TEN, 0L, ADMIN));
        assertThatThrownBy(() -> result.second().get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(ScreeningConflictException.class)
                .hasMessageContaining("историей бронирований");
        assertThat(result.first()).isPositive();
        assertThat(assignment(place)).isNotNull();
        assertThat(screenings.get(show.id()).hallId()).isNotEqualTo(target);
    }

    @Test
    void editCommitsFirstAndWaitingBookingRejectsOldVersionAndOldSeats() {
        long target = halls.createHall("Другой зал", List.of(2)).hall().id();
        var result =
                race(
                        () ->
                                screenings.update(
                                        show.id(),
                                        target,
                                        START.plusSeconds(60),
                                        BigDecimal.TEN,
                                        0L,
                                        ADMIN),
                        () ->
                                create(
                                        VIEWER,
                                        show,
                                        List.of(show.places().getFirst()),
                                        UUID.randomUUID()));
        assertThatThrownBy(() -> result.second().get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(BookingConflictException.class)
                .hasMessageContaining("Условия сеанса изменились");
        var edited = result.first();
        assertThat(edited.hallId()).isEqualTo(target);
        assertThatThrownBy(
                        () ->
                                bookings.create(
                                        VIEWER,
                                        show.id(),
                                        show.places(),
                                        UUID.randomUUID(),
                                        edited.version()))
                .isInstanceOf(InputValidationException.class)
                .hasMessageContaining("не принадлежат этому сеансу");
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class)).isZero();
        long newPlace =
                jdbc.queryForObject(
                        "select min(id) from screening_seats where screening_id = ?",
                        Long.class,
                        show.id());
        long booking =
                bookings.create(
                        VIEWER, show.id(), List.of(newPlace), UUID.randomUUID(), edited.version());
        assertThat(
                        jdbc.queryForObject(
                                "select price from booking_items where booking_id = ?",
                                BigDecimal.class,
                                booking))
                .isEqualByComparingTo(BigDecimal.TEN);
    }

    @Test
    void adminCancelsFirstAndWaitingEditCannotChangeCancelledScreening() {
        long target = halls.createHall("Другой зал", List.of(2)).hall().id();
        var result =
                race(
                        () -> {
                            cancellation.cancel(show.id(), ADMIN);
                            return null;
                        },
                        () ->
                                screenings.update(
                                        show.id(), target, START, BigDecimal.TEN, 0L, ADMIN));
        assertThatThrownBy(() -> result.second().get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(ScreeningConflictException.class)
                .hasMessageContaining("Отменённый сеанс");
        assertThat(screenings.get(show.id()).hallId()).isNotEqualTo(target);
    }

    @Test
    void staleBookingFormShowsNewTermsAndRequiresExplicitConfirmation() throws Exception {
        long hall = screenings.get(show.id()).hallId();
        long place = show.places().getFirst();
        var original = screenings.update(show.id(), hall, START, new BigDecimal("300"), 0L, ADMIN);
        mvc.perform(get(show.path()).with(user(VIEWER)))
                .andExpect(content().string(containsString("12:00:00")))
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "name=\"expectedVersion\" value=\""
                                                        + original.version()
                                                        + "\"")));
        var edited =
                screenings.update(
                        show.id(),
                        hall,
                        START.plusSeconds(3 * 3600),
                        new BigDecimal("600"),
                        original.version(),
                        ADMIN);
        var key = UUID.randomUUID();
        mvc.perform(
                        post(show.path())
                                .with(user(VIEWER))
                                .with(csrf())
                                .param("operationId", key.toString())
                                .param("expectedVersion", Long.toString(original.version()))
                                .param("screeningSeatId", Long.toString(place)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Условия сеанса изменились")))
                .andExpect(content().string(containsString("15:00:00")))
                .andExpect(content().string(containsString("600")))
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "name=\"expectedVersion\" value=\""
                                                        + edited.version()
                                                        + "\"")));
        assertThat(jdbc.queryForObject("select count(*) from bookings", Integer.class)).isZero();
        assertThat(assignment(place)).isNull();

        String confirmation =
                mvc.perform(
                                post(show.path())
                                        .with(user(VIEWER))
                                        .with(csrf())
                                        .param("operationId", key.toString())
                                        .param("expectedVersion", Long.toString(edited.version()))
                                        .param("screeningSeatId", Long.toString(place)))
                        .andExpect(status().isSeeOther())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        assertThat(jdbc.queryForObject("select price from booking_items", BigDecimal.class))
                .isEqualByComparingTo("600");
        mvc.perform(
                        post(show.path())
                                .with(user(VIEWER))
                                .with(csrf())
                                .param("operationId", key.toString())
                                .param("expectedVersion", Long.toString(original.version()))
                                .param("screeningSeatId", Long.toString(place)))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl(confirmation));
        assertThatThrownBy(
                        () ->
                                bookings.create(
                                        VIEWER,
                                        show.id(),
                                        List.of(show.places().getLast()),
                                        key,
                                        original.version()))
                .isInstanceOf(BookingConflictException.class)
                .hasMessageContaining("другой заявки");
    }

    @Test
    void createAndSameHallRescheduleSerializeOnTheHallLock() {
        var original = screenings.get(show.id());
        Instant slot = START.plusSeconds(7200);
        var result =
                race(
                        () ->
                                screenings.create(
                                        original.movieId(),
                                        original.hallId(),
                                        slot,
                                        BigDecimal.TEN),
                        () ->
                                screenings.update(
                                        show.id(),
                                        original.hallId(),
                                        slot,
                                        BigDecimal.ONE,
                                        original.version(),
                                        ADMIN),
                        () -> {
                            jdbc.execute("select pg_stat_clear_snapshot()");
                            var blocked =
                                    jdbc.queryForList(
                                            """
                                    select query from pg_stat_activity
                                      where pg_backend_pid() = any(pg_blocking_pids(pid))
                                    """,
                                            String.class);
                            assertThat(blocked)
                                    .singleElement()
                                    .asString()
                                    .containsIgnoringCase("from halls");
                        });
        assertThatThrownBy(() -> result.second().get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(ScreeningConflictException.class)
                .hasMessageContaining("уже запланирован сеанс");
        assertThat(screenings.get(show.id())).isEqualTo(original);
        assertThat(result.first().startsAt()).isEqualTo(slot);
        assertThat(
                        jdbc.queryForList(
                                "select id from screening_seats where screening_id = ? order by id",
                                Long.class,
                                show.id()))
                .isEqualTo(show.places());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rollsBackHallAndSeatsWhenAStartBecomesDueDuringSeatInsert(boolean oldStartBecomesDue) {
        var original = screenings.get(show.id());
        long target = halls.createHall("Зал для теста ожидания", List.of(2)).hall().id();
        Instant newStart = START.plusSeconds(oldStartBecomesDue ? 60 : -60);
        var now = new AtomicReference<>(START.minusSeconds(3600));
        when(clock.instant()).thenAnswer(invocation -> now.get());
        jdbc.execute(
                """
                create function test_wait_screening_seat() returns trigger language plpgsql as $$
                begin
                    perform pg_advisory_xact_lock(80501);
                    return new;
                end $$
                """);
        try {
            jdbc.execute(
                    """
                    create trigger test_wait_screening_seat before insert on screening_seats
                    for each row execute function test_wait_screening_seat()
                    """);
            var result =
                    race(
                            () -> {
                                jdbc.execute("select pg_advisory_xact_lock(80501)");
                                return null;
                            },
                            () ->
                                    screenings.update(
                                            show.id(),
                                            target,
                                            newStart,
                                            BigDecimal.TEN,
                                            original.version(),
                                            ADMIN),
                            () -> now.set(oldStartBecomesDue ? START : newStart));
            assertThatThrownBy(() -> result.second().get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOf(
                            oldStartBecomesDue
                                    ? ScreeningConflictException.class
                                    : InputValidationException.class);
            assertThat(screenings.get(show.id())).isEqualTo(original);
            assertThat(
                            jdbc.queryForList(
                                    "select id from screening_seats where screening_id = ? order by id",
                                    Long.class,
                                    show.id()))
                    .isEqualTo(show.places());
        } finally {
            jdbc.execute("drop trigger if exists test_wait_screening_seat on screening_seats");
            jdbc.execute("drop function test_wait_screening_seat()");
        }
    }

    private void assertClosed(Show screening) throws Exception {
        assertThatThrownBy(
                        () ->
                                create(
                                        VIEWER,
                                        screening,
                                        List.of(screening.places().getLast()),
                                        UUID.randomUUID()))
                .isInstanceOf(BookingConflictException.class);
        mvc.perform(get(screening.path()).with(user(VIEWER)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Бронирование на этот сеанс закрыто")))
                .andExpect(content().string(not(containsString("Подтвердить бронь"))));
    }

    private void assertConflict(Future<?> result, String message) {
        assertThatThrownBy(() -> result.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(BookingConflictException.class)
                .hasMessageContaining(message);
    }

    private <T, U> Race<T, U> race(Supplier<T> first, Callable<U> second) {
        return race(first, second, () -> {});
    }

    private <T, U> Race<T, U> race(Supplier<T> first, Callable<U> second, Runnable whileBlocked) {
        var worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
        var submitted = new AtomicReference<Future<U>>();
        try {
            T firstResult =
                    transactions.execute(
                            tx -> {
                                jdbc.execute("set local statement_timeout = '10s'");
                                T result = first.get();
                                int blocker =
                                        jdbc.queryForObject(
                                                "select pg_backend_pid()", Integer.class);
                                Future<U> waiting =
                                        worker.submit(
                                                () ->
                                                        transactions.execute(
                                                                workerTx -> {
                                                                    jdbc.execute(
                                                                            "set local statement_timeout = '10s'");
                                                                    try {
                                                                        return second.call();
                                                                    } catch (
                                                                            RuntimeException
                                                                                    exception) {
                                                                        throw exception;
                                                                    } catch (Exception exception) {
                                                                        throw new IllegalStateException(
                                                                                exception);
                                                                    }
                                                                }));
                                submitted.set(waiting);
                                awaitBlocked(waiting, blocker);
                                whileBlocked.run();
                                return result;
                            });
            Future<U> waiting = submitted.get();
            try {
                waiting.get(10, TimeUnit.SECONDS);
            } catch (ExecutionException expectedByCaller) {
                return new Race<>(firstResult, waiting);
            } catch (TimeoutException exception) {
                throw new AssertionError(
                        "second operation did not complete after commit", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("race interrupted", exception);
            }
            return new Race<>(firstResult, waiting);
        } finally {
            Future<U> waiting = submitted.get();
            if (waiting != null && !waiting.isDone()) {
                waiting.cancel(true);
            }
            worker.shutdownNow();
        }
    }

    private void awaitBlocked(Future<?> waiting, int blocker) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        do {
            boolean blocked =
                    jdbc.queryForObject(
                            """
                    select exists (select from pg_stat_activity where ? = any(pg_blocking_pids(pid)))
                    """,
                            Boolean.class,
                            blocker);
            if (blocked) {
                return;
            }
            assertThat(waiting.isDone())
                    .as("second operation should wait for the first transaction")
                    .isFalse();
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        } while (System.nanoTime() < deadline);
        throw new AssertionError("second operation did not block on the first transaction");
    }

    private long create(String login, Show screening, List<Long> places, UUID key) {
        return bookings.create(login, screening.id(), places, key, 0L);
    }

    private Long assignment(long place) {
        return jdbc.queryForObject(
                "select current_booking_item_id from screening_seats where id = ?",
                Long.class,
                place);
    }

    private Show createShow(Instant starts, Instant ends, boolean published) {
        Long movie =
                jdbc.queryForObject(
                        """
                insert into movies(title, description, genre, duration_minutes, age_rating, published)
                values ('Фильм для бронирования', 'Описание', 'Драма', 90, 12, ?) returning id
                """,
                        Long.class,
                        published);
        Long hall =
                jdbc.queryForObject(
                        "insert into halls(name) values ('Зал') returning id", Long.class);
        Long id =
                jdbc.queryForObject(
                        """
                insert into screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                values (?, ?, ?, ?, 120.50, 'SCHEDULED') returning id
                """,
                        Long.class,
                        movie,
                        hall,
                        Timestamp.from(starts),
                        Timestamp.from(ends));
        List<Long> places = new ArrayList<>();
        for (int number = 1; number <= 7; number++) {
            Long seat =
                    jdbc.queryForObject(
                            """
                    insert into seats(hall_id, row_number, seat_number) values (?, 1, ?) returning id
                    """,
                            Long.class,
                            hall,
                            number);
            places.add(
                    jdbc.queryForObject(
                            """
                    insert into screening_seats(screening_id, seat_id, hall_id) values (?, ?, ?) returning id
                    """,
                            Long.class,
                            id,
                            seat,
                            hall));
        }
        return new Show(id, List.copyOf(places));
    }

    private record Show(long id, List<Long> places) {
        String path() {
            return "/screenings/" + id + "/seats";
        }
    }

    private record Race<T, U>(T first, Future<U> second) {}
}
