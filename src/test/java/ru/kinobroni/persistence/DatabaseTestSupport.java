package ru.kinobroni.persistence;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.PostgresTestConfiguration;

/** Общие данные тестов БД; изменения откатываются после каждого теста. */
@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
abstract class DatabaseTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    long userId;
    long hallId;
    long seatId;
    long movieId;
    long screeningId;
    long screeningSeatId;

    @BeforeEach
    void prepareData() {
        userId = insertReturningId("""
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES (?, ?, 'USER', now()) RETURNING id
                """,
                "viewer", "$2a$10$test.fixture.only");
        hallId = insertReturningId("INSERT INTO halls(name) VALUES ('Зал 1') RETURNING id");
        seatId = insertReturningId(
                "INSERT INTO seats(hall_id, row_number, seat_number) VALUES (?, 1, 1) RETURNING id", hallId);
        movieId = insertReturningId("""
                INSERT INTO movies(title, description, genre, duration_minutes, age_rating)
                VALUES ('Фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """);
        screeningId = createScreening(hallId, "2030-01-01 10:00:00+00", "2030-01-01 11:30:00+00");
        screeningSeatId = insertReturningId("""
                INSERT INTO screening_seats(screening_id, seat_id, hall_id)
                VALUES (?, ?, ?) RETURNING id
                """,
                screeningId, seatId, hallId);
    }

    long createScreening(long hallId, String start, String end) {
        return insertReturningId("""
                INSERT INTO screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                VALUES (?, ?, CAST(? AS timestamptz), CAST(? AS timestamptz), 300, 'SCHEDULED')
                RETURNING id
                """,
                movieId, hallId, start, end);
    }

    long createBooking(long screeningId, UUID operationId) {
        return insertReturningId("""
                INSERT INTO bookings(user_id, screening_id, number, status, created_at, operation_id)
                VALUES (?, ?, ?, 'ACTIVE', now(), ?) RETURNING id
                """,
                userId, screeningId, UUID.randomUUID(), operationId);
    }

    long insertReturningId(String sql, Object... arguments) {
        return jdbc.queryForObject(sql, Long.class, arguments);
    }
}
