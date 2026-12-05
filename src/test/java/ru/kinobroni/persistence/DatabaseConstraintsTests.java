package ru.kinobroni.persistence;

import java.sql.SQLException;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseConstraintsTests extends DatabaseTestSupport {

    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String CHECK_VIOLATION = "23514";
    private static final String EXCLUSION_VIOLATION = "23P01";

    @Test
    void rejectsUnnormalizedLogin() {
        assertConstraintViolation(CHECK_VIOLATION, () -> jdbc.update(
                """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES (' Viewer ', 'hash', 'USER', now())
                """));
    }

    @Test
    void rejectsDuplicateLogin() {
        assertConstraintViolation(UNIQUE_VIOLATION, () -> jdbc.update(
                """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES ('viewer', 'hash', 'USER', now())
                """));
    }

    @Test
    void rejectsDuplicateSeat() {
        assertConstraintViolation(UNIQUE_VIOLATION, () -> jdbc.update(
                "INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, 1, 1)", hallId));
    }

    @Test
    void rejectsSeatFromAnotherHall() {
        long otherHall = insertReturningId("INSERT INTO halls(name) VALUES ('Другой зал') RETURNING id");
        long otherSeat = insertReturningId(
                "INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, 1, 1) RETURNING id", otherHall);
        assertConstraintViolation(FOREIGN_KEY_VIOLATION, () -> jdbc.update(
                "INSERT INTO screening_seats(screening_id, seat_id, hall_id) VALUES (?, ?, ?)",
                screeningId, otherSeat, hallId));
    }

    @Test
    void rejectsHallDifferentFromScreeningHall() {
        long otherHall = insertReturningId("INSERT INTO halls(name) VALUES ('Другой зал') RETURNING id");
        long otherSeat = insertReturningId(
                "INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, 1, 1) RETURNING id", otherHall);
        assertConstraintViolation(FOREIGN_KEY_VIOLATION, () -> jdbc.update(
                "INSERT INTO screening_seats(screening_id, seat_id, hall_id) VALUES (?, ?, ?)",
                screeningId, otherSeat, otherHall));
    }

    @Test
    void rejectsOverlappingScreenings() {
        assertConstraintViolation(EXCLUSION_VIOLATION,
                () -> createScreening(hallId, "2030-01-01 11:00:00+00", "2030-01-01 12:00:00+00"));
    }

    @Test
    void allowsAdjacentScreenings() {
        assertThat(createScreening(hallId, "2030-01-01 11:30:00+00", "2030-01-01 13:00:00+00"))
                .isPositive();
    }

    @Test
    void allowsOverlapWithCancelledScreening() {
        jdbc.update("UPDATE screenings SET status = 'CANCELLED' WHERE id = ?", screeningId);
        assertThat(createScreening(hallId, "2030-01-01 10:00:00+00", "2030-01-01 11:30:00+00")).isPositive();
    }

    @Test
    void rejectsItemWithDifferentScreeningThanBooking() {
        long bookingId = createBooking(screeningId, UUID.randomUUID());
        long otherScreening = createScreening(hallId, "2030-01-01 12:00:00+00", "2030-01-01 13:30:00+00");
        long otherScreeningSeat = insertReturningId("""
                INSERT INTO screening_seats(screening_id, seat_id, hall_id)
                VALUES (?, ?, ?) RETURNING id
                """, otherScreening, seatId, hallId);
        assertConstraintViolation(FOREIGN_KEY_VIOLATION, () -> jdbc.update(
                """
                INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                VALUES (?, ?, ?, 300)
                """, bookingId, otherScreeningSeat, otherScreening));
    }

    @Test
    void rejectsItemWithDifferentScreeningThanSeat() {
        long otherScreening = createScreening(hallId, "2030-01-01 12:00:00+00", "2030-01-01 13:30:00+00");
        long bookingId = createBooking(otherScreening, UUID.randomUUID());
        assertConstraintViolation(FOREIGN_KEY_VIOLATION, () -> jdbc.update(
                """
                INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                VALUES (?, ?, ?, 300)
                """, bookingId, screeningSeatId, otherScreening));
    }

    @Test
    void rejectsAssignmentToAnotherSeat() {
        long bookingId = createBooking(screeningId, UUID.randomUUID());
        long itemId = insertReturningId("""
                INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                VALUES (?, ?, ?, 300) RETURNING id
                """,
                bookingId, screeningSeatId, screeningId);
        long secondSeat = insertReturningId(
                "INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, 1, 2) RETURNING id", hallId);
        long secondScreeningSeat = insertReturningId("""
                INSERT INTO screening_seats(screening_id, seat_id, hall_id)
                VALUES (?, ?, ?) RETURNING id
                """,
                screeningId, secondSeat, hallId);
        assertConstraintViolation(FOREIGN_KEY_VIOLATION, () -> jdbc.update(
                "UPDATE screening_seats SET current_booking_item_id = ? WHERE id = ?", itemId, secondScreeningSeat));
    }

    @Test
    void rejectsRepeatedOperationForSameUser() {
        UUID operation = UUID.randomUUID();
        createBooking(screeningId, operation);
        assertConstraintViolation(UNIQUE_VIOLATION, () -> createBooking(screeningId, operation));
    }

    @Test
    void rejectsCancellationWithoutReasonAndTime() {
        long bookingId = createBooking(screeningId, UUID.randomUUID());
        assertConstraintViolation(CHECK_VIOLATION,
                () -> jdbc.update("UPDATE bookings SET status = 'CANCELLED' WHERE id = ?", bookingId));
    }

    private void assertConstraintViolation(String sqlState, ThrowingCallable operation) {
        assertThatThrownBy(operation)
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo(sqlState));
    }
}
