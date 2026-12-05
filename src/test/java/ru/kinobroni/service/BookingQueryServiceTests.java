package ru.kinobroni.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.service.dto.BookingView;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import(PostgresTestConfiguration.class)
@Transactional
class BookingQueryServiceTests {

    private static final Instant CREATED_AT = Instant.parse("2029-12-01T10:00:00Z");

    @Autowired
    private BookingQueryService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper json;

    private long firstUserId;
    private long secondUserId;
    private long hallId;
    private long screeningId;
    private long firstPlaceId;
    private long secondPlaceId;
    private long lastRowPlaceId;

    @BeforeEach
    void prepareData() {
        firstUserId = createUser("first_viewer");
        secondUserId = createUser("second_viewer");
        hallId = insertReturningId("INSERT INTO halls(name) VALUES ('Основной зал') RETURNING id");
        long movieId = insertReturningId("""
                INSERT INTO movies(title, description, genre, duration_minutes, age_rating)
                VALUES ('Тестовый фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """);
        screeningId = insertReturningId("""
                INSERT INTO screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                VALUES (?, ?, '2030-01-01 10:00:00+00', '2030-01-01 11:30:00+00', 500, 'SCHEDULED')
                RETURNING id
                """, movieId, hallId);
        firstPlaceId = createPlace(1, 1);
        secondPlaceId = createPlace(1, 2);
        lastRowPlaceId = createPlace(2, 1);
    }

    @Test
    void pagesBookingsOfAllUsersWithStableOrder() {
        SavedBooking first = createBooking(firstUserId, CREATED_AT, BookingStatus.ACTIVE, "300.00", firstPlaceId);
        SavedBooking second = createBooking(secondUserId, CREATED_AT, BookingStatus.ACTIVE, "300.00", secondPlaceId);
        SavedBooking older = createBooking(firstUserId, CREATED_AT.minusSeconds(3600),
                BookingStatus.CANCELLED, "300.00", firstPlaceId);

        Page<BookingView> firstPage = service.listBookings(0, 2);
        assertThat(firstPage.getTotalElements()).isEqualTo(3);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getContent()).extracting(BookingView::id).containsExactly(second.id(), first.id());
        assertThat(firstPage.getContent()).extracting(view -> view.user().id())
                .containsExactly(secondUserId, firstUserId);
        assertThat(firstPage.getContent()).extracting(view -> view.seats().getFirst().seatNumber())
                .containsExactly(2, 1);
        assertThat(service.listBookings(1, 2).getContent()).extracting(BookingView::id).containsExactly(older.id());

        Page<BookingView> beyondLast = service.listBookings(2, 2);
        assertThat(beyondLast.getContent()).isEmpty();
        assertThat(beyondLast.getTotalElements()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void returnsEmptyPageWhenThereAreNoBookings(int size) {
        Page<BookingView> page = service.listBookings(0, size);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
        assertThat(page.getSize()).isEqualTo(size);
    }

    @Test
    void readsBookingDetailsWithSavedPricesAndOrderedSeats() throws Exception {
        SavedBooking saved = createBooking(firstUserId, CREATED_AT, BookingStatus.ACTIVE,
                "300.00", lastRowPlaceId, firstPlaceId);

        BookingView view = service.getBooking(saved.id());

        assertThat(view.id()).isEqualTo(saved.id());
        assertThat(view.number()).isEqualTo(saved.number());
        assertThat(view.status()).isEqualTo(BookingStatus.ACTIVE);
        assertThat(view.createdAt()).isEqualTo(CREATED_AT);
        assertThat(view.cancelledAt()).isNull();
        assertThat(view.cancellationReason()).isNull();
        assertThat(view.user()).isEqualTo(new BookingView.UserInfo(firstUserId, "first_viewer"));
        assertThat(view.screening()).isEqualTo(new BookingView.ScreeningInfo(screeningId,
                "Тестовый фильм", "Основной зал", Instant.parse("2030-01-01T10:00:00Z"),
                Instant.parse("2030-01-01T11:30:00Z"), ScreeningStatus.SCHEDULED));
        assertThat(view.seats()).extracting(BookingView.BookedSeat::rowNumber, BookingView.BookedSeat::seatNumber)
                .containsExactly(tuple(1, 1), tuple(2, 1));
        assertThat(view.seats()).allSatisfy(seat -> assertThat(seat.price()).isEqualByComparingTo("300.00"));
        assertThat(view.totalPrice()).isEqualByComparingTo("600.00");
        assertThat(json.writeValueAsString(view))
                .doesNotContain("passwordHash", "$2a$10$test.fixture.only", "operationId");
    }

    @Test
    void retainsCancelledBookingDetailsAfterSeatIsRebooked() {
        SavedBooking old = createBooking(firstUserId, CREATED_AT.minusSeconds(3600),
                BookingStatus.CANCELLED, "300.00", secondPlaceId);
        SavedBooking current = createBooking(secondUserId, CREATED_AT, BookingStatus.ACTIVE, "500.00", secondPlaceId);

        BookingView oldView = service.getBooking(old.id());
        BookingView currentView = service.getBooking(current.id());

        assertThat(oldView.status()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(oldView.cancelledAt()).isEqualTo(CREATED_AT.minusSeconds(3540));
        assertThat(oldView.cancellationReason()).isEqualTo("Отмена пользователем");
        assertThat(oldView.user().id()).isEqualTo(firstUserId);
        assertThat(oldView.totalPrice()).isEqualByComparingTo("300.00");
        assertThat(currentView.totalPrice()).isEqualByComparingTo("500.00");
        assertThat(oldView.seats().getFirst().seatId()).isEqualTo(currentView.seats().getFirst().seatId());
    }

    @Test
    void includesBookingsForCancelledScreeningsAndArchivedHalls() {
        SavedBooking saved = createBooking(firstUserId, CREATED_AT, BookingStatus.CANCELLED, "300.00", firstPlaceId);
        jdbc.update("UPDATE screenings SET status = 'CANCELLED' WHERE id = ?", screeningId);
        jdbc.update("UPDATE halls SET archived = true WHERE id = ?", hallId);

        Page<BookingView> page = service.listBookings(0, 20);

        assertThat(page.getContent()).extracting(BookingView::id).containsExactly(saved.id());
        assertThat(page.getContent().getFirst().screening().status()).isEqualTo(ScreeningStatus.CANCELLED);
        assertThat(page.getContent().getFirst().totalPrice()).isEqualByComparingTo("300.00");
    }

    @Test
    void reportsMissingBooking() {
        assertThatThrownBy(() -> service.getBooking(Long.MAX_VALUE)).isInstanceOf(BookingNotFoundException.class);
    }

    @Test
    void loadsPageWithoutQueryPerBookingOrSeat() {
        createBooking(firstUserId, CREATED_AT, BookingStatus.ACTIVE, "300.00", firstPlaceId, lastRowPlaceId);
        createBooking(secondUserId, CREATED_AT, BookingStatus.ACTIVE, "300.00", secondPlaceId);
        createBooking(firstUserId, CREATED_AT.minusSeconds(3600), BookingStatus.CANCELLED, "300.00", firstPlaceId);
        entityManager.clear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        Page<BookingView> page = service.listBookings(0, 2);

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).allSatisfy(view -> assertThat(view.seats()).isNotEmpty());
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(3);
    }

    private long createUser(String login) {
        return insertReturningId("""
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES (?, ?, 'USER', now()) RETURNING id
                """, login, "$2a$10$test.fixture.only");
    }

    private long createPlace(int row, int number) {
        long seatId = insertReturningId("""
                INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, ?, ?) RETURNING id
                """, hallId, row, number);
        return insertReturningId("""
                INSERT INTO screening_seats(screening_id, seat_id, hall_id) VALUES (?, ?, ?) RETURNING id
                """, screeningId, seatId, hallId);
    }

    private SavedBooking createBooking(long userId, Instant createdAt, BookingStatus status,
                                       String price, long... placeIds) {
        UUID number = UUID.randomUUID();
        boolean cancelled = status == BookingStatus.CANCELLED;
        long bookingId = insertReturningId("""
                INSERT INTO bookings(user_id, screening_id, number, status, created_at,
                                     cancelled_at, cancellation_reason, operation_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, userId, screeningId, number, status.name(), createdAt.atOffset(ZoneOffset.UTC),
                cancelled ? createdAt.plusSeconds(60).atOffset(ZoneOffset.UTC) : null,
                cancelled ? "Отмена пользователем" : null, UUID.randomUUID());
        for (long placeId : placeIds) {
            long itemId = insertReturningId("""
                    INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                    VALUES (?, ?, ?, ?) RETURNING id
                    """, bookingId, placeId, screeningId, new BigDecimal(price));
            if (!cancelled) {
                jdbc.update("UPDATE screening_seats SET current_booking_item_id = ? WHERE id = ?", itemId, placeId);
            }
        }
        return new SavedBooking(bookingId, number);
    }

    private long insertReturningId(String sql, Object... arguments) {
        return jdbc.queryForObject(sql, Long.class, arguments);
    }

    private record SavedBooking(long id, UUID number) {
    }
}
