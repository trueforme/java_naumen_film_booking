package ru.kinobroni.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.kinobroni.PostgresTestConfiguration;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.regex.Pattern;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class MovieCatalogIntegrationTests {

    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private static final Pattern MOVIE_LINK = Pattern.compile("href=\"(/movies/\\d+)\"");
    private static final Pattern SEATS_LINK = Pattern.compile("href=\"(/screenings/\\d+/seats)\"");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean private Clock clock;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(NOW);
        jdbc.execute("TRUNCATE movies, halls, users RESTART IDENTITY CASCADE");
    }

    @Test
    void guestCanFollowLinksFromHomeToSeatsAndCannotSeeUnpublishedFilms() throws Exception {
        long hidden = movie("Скрытый фильм", "Скрытое описание", false);
        long published = movie("Открытый фильм", "Описание открытого фильма", true);
        long hall = hall("Первый зал");
        long screening =
                show(
                        published,
                        hall,
                        NOW.plusSeconds(600),
                        NOW.plusSeconds(6000),
                        "SCHEDULED",
                        "350.50");
        addSeat(screening, hall, 1);

        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/movies\"")));
        mvc.perform(get("/movies"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/movies/" + published + "\"")))
                .andExpect(content().string(containsString("Открытый фильм")))
                .andExpect(content().string(containsString("Драма")))
                .andExpect(content().string(containsString("90 мин")))
                .andExpect(content().string(containsString("12+")))
                .andExpect(content().string(not(containsString("Скрытый фильм"))));
        mvc.perform(get("/movies/{id}", published))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Описание открытого фильма")))
                .andExpect(content().string(containsString("Первый зал")))
                .andExpect(content().string(containsString("01.01.2030 12:10:00")))
                .andExpect(content().string(containsString("Дата и время (UTC)")))
                .andExpect(content().string(containsString("350.50 ₽")))
                .andExpect(
                        content().string(containsString("href=\"" + seatsPath(screening) + "\"")))
                .andExpect(content().string(containsString("Выбрать места")));
        mvc.perform(get(seatsPath(screening)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Открытый фильм")))
                .andExpect(content().string(containsString("Место 1 — свободно")));

        for (long id : new long[] {hidden, Long.MAX_VALUE}) {
            mvc.perform(get("/movies/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(content().string(containsString("Страница не найдена")))
                    .andExpect(content().string(not(containsString("Скрытый фильм"))))
                    .andExpect(content().string(not(containsString("Скрытое описание"))));
        }
    }

    @Test
    void showsSeparateEmptyStatesForCatalogAndSchedule() throws Exception {
        movie("Скрытый фильм", "Описание", false);
        mvc.perform(get("/movies"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("В афише пока нет фильмов")));

        long movie = movie("Фильм без сеансов", "Описание", true);
        mvc.perform(get("/movies/{id}", movie))
                .andExpect(status().isOk())
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "Сейчас нет сеансов, открытых для бронирования")))
                .andExpect(content().string(not(containsString("Выбрать места"))));
    }

    @Test
    void selectsOnlyOpenSessionsForThisMovieInStartThenIdOrder() throws Exception {
        long movie = movie("Фильм с расписанием", "Описание", true);
        long otherMovie = movie("Другой фильм", "Описание", true);
        long firstHall = hall("Первый зал");
        long secondHall = hall("Второй зал");
        Instant future = NOW.plusSeconds(3600);
        Instant end = future.plusSeconds(5400);
        long futureFirst = show(movie, firstHall, future, end, "SCHEDULED", "300.00");
        long futureSecond = show(movie, secondHall, future, end, "SCHEDULED", "450.75");
        long inGrace =
                show(
                        movie,
                        firstHall,
                        NOW.minusSeconds(1200).plusNanos(1000),
                        future,
                        "SCHEDULED",
                        "250.00");
        addSeat(inGrace, firstHall, 1);
        addSeat(futureFirst, firstHall, 1);
        addSeat(futureSecond, secondHall, 1);
        show(movie, secondHall, NOW.minusSeconds(1200), future, "SCHEDULED", "270.00");
        show(movie, hall("Короткие сеансы"), NOW.minusSeconds(600), NOW, "SCHEDULED", "100.00");
        show(movie, firstHall, future, end, "CANCELLED", "150.00");
        show(otherMovie, secondHall, end, end.plusSeconds(5400), "SCHEDULED", "500.00");

        String html =
                mvc.perform(get("/movies/{id}", movie))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        assertThat(SEATS_LINK.matcher(html).results().map(match -> match.group(1)).toList())
                .containsExactly(
                        seatsPath(inGrace), seatsPath(futureFirst), seatsPath(futureSecond));
        assertThat(html.replaceAll("\\s+", " "))
                .contains(linkWithLabel(futureFirst, "01.01.2030 13:00:00", "Первый зал"))
                .contains(linkWithLabel(futureSecond, "01.01.2030 13:00:00", "Второй зал"))
                .doesNotContain("270.00", "100.00", "150.00", "500.00", "Свободных мест нет");
    }

    @Test
    void pagesPublishedCardsWithStableOrderingEvenWhenTitlesMatch() throws Exception {
        var expectedLinks = new ArrayList<String>();
        for (int i = 0; i < 21; i++) {
            expectedLinks.add(
                    "/movies/" + movie("Одинаковое название", "Только для деталей", true));
            movie("Одинаковое название", "Скрытый фильм", false);
        }
        String first = catalogPage(0);
        String second = catalogPage(1);
        assertThat(MOVIE_LINK.matcher(first).results().map(match -> match.group(1)).toList())
                .containsExactlyElementsOf(expectedLinks.subList(0, 20));
        assertThat(MOVIE_LINK.matcher(second).results().map(match -> match.group(1)).toList())
                .containsExactly(expectedLinks.getLast());
        assertThat(first)
                .contains("href=\"/movies?page=1\" rel=\"next\"", "Страница 1 из 2")
                .doesNotContain("Только для деталей");
        assertThat(second)
                .contains("href=\"/movies?page=0\" rel=\"prev\"", "Страница 2 из 2")
                .doesNotContain("rel=\"next\"");
        assertThat(catalogPage(2)).contains("Такой страницы нет", "К первой странице");
        for (int page : new int[] {-1, Integer.MAX_VALUE}) {
            mvc.perform(get("/movies").param("page", Integer.toString(page)))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void preservesDescriptionLineBreaksAndEscapesHtml() throws Exception {
        long movie =
                movie(
                        "Длинноеназвание".repeat(16),
                        "Первый абзац\n\n<strong>Второй абзац</strong>",
                        true);
        assertThat(catalogPage(0)).contains("card-body movie-wrap");
        mvc.perform(get("/movies/{id}", movie))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"h2 movie-wrap\"")))
                .andExpect(
                        content()
                                .string(
                                        containsString(
                                                "class=\"movie-description movie-wrap\">Первый абзац\n\n&lt;strong&gt;Второй абзац&lt;/strong&gt;")))
                .andExpect(content().string(not(containsString("<strong>Второй абзац</strong>"))));
    }

    @Test
    void soldOutShowtimeRemainsVisibleWithoutSeatLink() throws Exception {
        long movie = movie("Фильм с занятыми местами", "Описание", true);
        long hall = hall("Первый зал");
        long soldOut = show(movie, hall, NOW, NOW.plusSeconds(5400), "SCHEDULED", "200.00");
        long available =
                show(
                        movie,
                        hall,
                        NOW.plusSeconds(5400),
                        NOW.plusSeconds(10800),
                        "SCHEDULED",
                        "350.00");
        long occupied = addSeat(soldOut, hall, 1);
        long user =
                jdbc.queryForObject(
                        "insert into users(login, password_hash, role, registered_at) values ('catalog-viewer', 'unused', 'USER', now()) returning id",
                        Long.class);
        long booking =
                jdbc.queryForObject(
                        """
                insert into bookings(user_id, screening_id, number, status, created_at, operation_id)
                values (?, ?, gen_random_uuid(), 'ACTIVE', now(), gen_random_uuid()) returning id
                """,
                        Long.class,
                        user,
                        soldOut);
        long item =
                jdbc.queryForObject(
                        """
                insert into booking_items(booking_id, screening_seat_id, screening_id, price)
                values (?, ?, ?, 200) returning id
                """,
                        Long.class,
                        booking,
                        occupied,
                        soldOut);
        jdbc.update(
                "update screening_seats set current_booking_item_id = ? where id = ?",
                item,
                occupied);
        addSeat(available, hall, 1);

        mvc.perform(get("/movies/{id}", movie))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("200.00 ₽")))
                .andExpect(content().string(containsString("Свободных мест нет")))
                .andExpect(content().string(not(containsString(seatsPath(soldOut)))))
                .andExpect(content().string(containsString(seatsPath(available))));
    }

    private String catalogPage(int page) throws Exception {
        return mvc.perform(get("/movies").param("page", Integer.toString(page)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private long addSeat(long screening, long hall, int number) {
        jdbc.update(
                "insert into seats(hall_id, row_number, seat_number) values (?, 1, ?) on conflict do nothing",
                hall,
                number);
        return jdbc.queryForObject(
                """
                insert into screening_seats(screening_id, seat_id, hall_id)
                select ?, id, hall_id from seats where hall_id = ? and row_number = 1 and seat_number = ?
                returning id
                """,
                Long.class,
                screening,
                hall,
                number);
    }

    private static String linkWithLabel(long screening, String start, String hall) {
        return "href=\"%s\" aria-label=\"Выбрать места — %s (UTC), %s, сеанс №%d\""
                .formatted(seatsPath(screening), start, hall, screening);
    }

    private long movie(String title, String description, boolean published) {
        return jdbc.queryForObject(
                """
                insert into movies(title, description, genre, duration_minutes, age_rating, published)
                values (?, ?, 'Драма', 90, 12, ?) returning id
                """,
                Long.class,
                title,
                description,
                published);
    }

    private long hall(String name) {
        return jdbc.queryForObject(
                "insert into halls(name) values (?) returning id", Long.class, name);
    }

    private long show(
            long movie, long hall, Instant starts, Instant ends, String status, String price) {
        return jdbc.queryForObject(
                """
                insert into screenings(movie_id, hall_id, starts_at, ends_at, status, price)
                values (?, ?, ?, ?, ?, ?) returning id
                """,
                Long.class,
                movie,
                hall,
                Timestamp.from(starts),
                Timestamp.from(ends),
                status,
                new BigDecimal(price));
    }

    private static String seatsPath(long screening) {
        return "/screenings/" + screening + "/seats";
    }
}
