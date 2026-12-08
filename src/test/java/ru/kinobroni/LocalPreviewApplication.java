package ru.kinobroni;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import ru.kinobroni.service.HallService;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Локальная проверка интерфейса с временной БД и тестовым администратором. */
public class LocalPreviewApplication {

    public static void main(String[] args) {
        String[] options = Arrays.copyOf(args, args.length + 1);
        options[args.length] = "--server.address=127.0.0.1";
        SpringApplication.from(FilmBookingApplication::main)
                .with(PostgresTestConfiguration.class, PreviewConfiguration.class)
                .run(options);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class PreviewConfiguration {

        @Bean
        ApplicationRunner previewData(
                HallService halls,
                JdbcTemplate jdbc,
                PlatformTransactionManager transactions,
                Environment environment,
                PasswordEncoder passwords) {
            return args ->
                    new TransactionTemplate(transactions)
                            .executeWithoutResult(
                                    tx -> {
                                        jdbc.update(
                                                """
                        INSERT INTO users(login, password_hash, role, registered_at)
                        VALUES ('preview', ?, 'ADMIN', now())
                        """,
                                                passwords.encode(
                                                        environment.getRequiredProperty(
                                                                "PREVIEW_PASSWORD")));
                                        var hall =
                                                halls.createHall(
                                                        "Демонстрационный зал", List.of(3, 3));
                                        halls.createHall("Малый зал", List.of(2, 2));
                                        long user =
                                                jdbc.queryForObject(
                                                        """
                        INSERT INTO users(login, password_hash, role, registered_at)
                        VALUES ('viewer', ?, 'USER', now()) RETURNING id
                        """,
                                                        Long.class,
                                                        passwords.encode(
                                                                UUID.randomUUID().toString()));
                                        long movie =
                                                jdbc.queryForObject(
                                                        """
                        INSERT INTO movies(title, description, genre, duration_minutes, age_rating, published)
                        VALUES ('Тестовый фильм', 'Описание', 'Драма', 90, 12, true) RETURNING id
                        """,
                                                        Long.class);
                                        long screening =
                                                jdbc.queryForObject(
                                                        """
                        INSERT INTO screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                        VALUES (?, ?, '2030-01-01 10:00:00+00', '2030-01-01 11:30:00+00', 300, 'SCHEDULED')
                        RETURNING id
                        """,
                                                        Long.class,
                                                        movie,
                                                        hall.hall().id());
                                        jdbc.update(
                                                """
                        INSERT INTO screening_seats(screening_id, seat_id, hall_id)
                        SELECT ?, id, hall_id FROM seats WHERE hall_id = ?
                        """,
                                                screening,
                                                hall.hall().id());
                                        List<Long> places =
                                                jdbc.queryForList(
                                                        """
                        SELECT id FROM screening_seats WHERE screening_id = ? ORDER BY id LIMIT 2
                        """,
                                                        Long.class,
                                                        screening);
                                        for (int i = 0; i < places.size(); i++) {
                                            long booking =
                                                    jdbc.queryForObject(
                                                            """
                            INSERT INTO bookings(user_id, screening_id, number, status, created_at, operation_id)
                            VALUES (?, ?, ?, 'ACTIVE', '2029-12-01 10:00:00+00', ?) RETURNING id
                            """,
                                                            Long.class,
                                                            user,
                                                            screening,
                                                            UUID.randomUUID(),
                                                            UUID.randomUUID());
                                            long item =
                                                    jdbc.queryForObject(
                                                            """
                            INSERT INTO booking_items(booking_id, screening_seat_id, screening_id, price)
                            VALUES (?, ?, ?, 300) RETURNING id
                            """,
                                                            Long.class,
                                                            booking,
                                                            places.get(i),
                                                            screening);
                                            if (i == 0) {
                                                jdbc.update(
                                                        "UPDATE screening_seats SET current_booking_item_id = ? WHERE id = ?",
                                                        item,
                                                        places.get(i));
                                            } else {
                                                jdbc.update(
                                                        """
                                UPDATE bookings SET status = 'CANCELLED', cancelled_at = '2029-12-01 11:00:00+00',
                                                    cancellation_reason = 'Отмена пользователем'
                                WHERE id = ?
                                """,
                                                        booking);
                                            }
                                        }
                                    });
        }
    }
}
