package ru.kinobroni.web.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.service.AdminScreeningService;
import ru.kinobroni.service.HallService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfiguration.class)
class AdminMovieIntegrationTests {

    private static final String API = "/api/admin/movies";
    private static final String PAGE = "/admin/movies";
    private static final String VALID =
            """
            {"title":"  Новый фильм  ","description":"Описание","genre":"Драма","durationMinutes":90,"ageRating":12}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private HallService halls;
    @Autowired private AdminScreeningService screenings;

    @Test
    @Transactional
    void createsEditsAndReversesPublicationThroughApiWithoutChangingScreeningOrBooking()
            throws Exception {
        long id = create();
        long hall = halls.createHall("Зал для фильма", List.of(1)).hall().id();
        var screening =
                screenings.create(id, hall, Instant.parse("2099-01-01T10:00:00Z"), BigDecimal.TEN);
        Long viewer =
                jdbc.queryForObject(
                        """
                INSERT INTO users(login, password_hash, role, registered_at)
                VALUES ('movie-viewer', 'fixture', 'USER', now()) RETURNING id
                """,
                        Long.class);
        Long booking =
                jdbc.queryForObject(
                        """
                INSERT INTO bookings(user_id, screening_id, number, status, created_at, operation_id)
                VALUES (?, ?, gen_random_uuid(), 'ACTIVE', now(), gen_random_uuid()) RETURNING id
                """,
                        Long.class,
                        viewer,
                        screening.id());
        var bookingBefore = jdbc.queryForMap("SELECT * FROM bookings WHERE id = ?", booking);
        publication(id, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true));
        mvc.perform(
                        put(API + "/" + id)
                                .with(admin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        VALID.replace("Новый фильм", "После правки")
                                                .replace("90", "110")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(true));
        publication(id, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(false));
        mvc.perform(get(API + "/" + id).with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("После правки"))
                .andExpect(jsonPath("$.durationMinutes").value(110))
                .andExpect(jsonPath("$.published").value(false));
        mvc.perform(get(API).param("size", "1").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(id));
        assertThat(screenings.get(screening.id()).endsAt()).isEqualTo(screening.endsAt());
        assertThat(jdbc.queryForMap("SELECT * FROM bookings WHERE id = ?", booking))
                .isEqualTo(bookingBefore);
        assertThat(screenings.creationOptions().movies()).anyMatch(option -> option.id() == id);
    }

    @Test
    @Transactional
    void createsEditsAndPublishesUsingRenderedForms() throws Exception {
        mvc.perform(get(PAGE + "/new").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        String edit =
                mvc.perform(movieForm(PAGE, "Фильм из формы", "90", "false"))
                        .andExpect(status().is3xxRedirection())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        mvc.perform(get(edit).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Фильм из формы")));
        String item = edit.substring(0, edit.lastIndexOf('/'));
        mvc.perform(movieForm(item, "Фильм после правки", "91", "false"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(
                        post(item + "/publication")
                                .with(admin())
                                .with(csrf())
                                .param("published", "true"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(PAGE).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Фильм после правки")))
                .andExpect(content().string(containsString("91 мин.")))
                .andExpect(content().string(containsString("Опубликован")));
    }

    @Test
    @Transactional
    void staleEditCannotRepublishMovieThroughFormOrApi() throws Exception {
        long id = create();
        publication(id, true).andExpect(status().isOk());
        String item = PAGE + "/" + id;
        String edit =
                mvc.perform(get(item + "/edit").with(admin()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        publication(id, false).andExpect(jsonPath("$.published").value(false));
        mvc.perform(movieForm(item, "Правка из старой формы", "90", "true"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get(API + "/" + id).with(admin()))
                .andExpect(jsonPath("$.title").value("Правка из старой формы"))
                .andExpect(jsonPath("$.published").value(false));
        assertThat(edit).doesNotContain("name=\"published\"");
        mvc.perform(
                        put(API + "/" + id)
                                .with(admin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(VALID.strip().replace("}", ",\"published\":true}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.published").value(false));
    }

    @Test
    @Transactional
    void publicationWithoutParameterReturnsBadRequestAndKeepsState() throws Exception {
        long id = create();
        publication(id, true).andExpect(status().isOk());
        mvc.perform(post(PAGE + "/" + id + "/publication").with(admin()).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(API + "/" + id).with(admin()))
                .andExpect(jsonPath("$.published").value(true));
    }

    @Test
    @Transactional
    void acceptsSupplementaryCharactersAtTitleAndGenreLimits() throws Exception {
        String title = "а".repeat(254) + "🎬";
        String genre = "а".repeat(99) + "🎬";
        mvc.perform(get(PAGE + "/new").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("maxlength="))));
        String edit =
                mvc.perform(movieForm(PAGE, title, "90", "false", genre))
                        .andExpect(status().is3xxRedirection())
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        long id = Long.parseLong(edit.split("/")[3]);
        mvc.perform(get(API + "/" + id).with(admin()))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.genre").value(genre));
        createApi(VALID.replace("Новый фильм", title + "а")).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidInputAndMissingMovies() throws Exception {
        for (String invalid :
                List.of(
                        VALID.replace("Новый фильм", " "),
                        VALID.replace("Драма", "а".repeat(101)),
                        VALID.replace("90", "90.5"),
                        VALID.replace("90", "0"),
                        VALID.replace("90", "2147483648"),
                        VALID.replace("12", "-1"))) {
            createApi(invalid).andExpect(status().isBadRequest());
        }
        mvc.perform(movieForm(PAGE, "Фильм", "90.5", "false"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("укажите целое число")));
        mvc.perform(get(PAGE + "/9999/edit").with(admin())).andExpect(status().isNotFound());
        mvc.perform(get(API + "/9999").with(admin())).andExpect(status().isNotFound());
        mvc.perform(
                        put(API + "/9999")
                                .with(admin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(VALID))
                .andExpect(status().isNotFound());
        publication(9999, false).andExpect(status().isNotFound());
    }

    @Test
    void enforcesAdminRoleAndCsrf() throws Exception {
        mvc.perform(get(PAGE)).andExpect(redirectedUrlPattern("**/login"));
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(get(PAGE).with(user("viewer").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get(API).with(user("viewer").roles("USER"))).andExpect(status().isForbidden());
        for (MockHttpServletRequestBuilder request :
                List.of(
                        post(PAGE),
                        post(PAGE + "/1"),
                        post(PAGE + "/1/publication"),
                        post(API),
                        put(API + "/1"),
                        put(API + "/1/publication"))) {
            mvc.perform(request.with(admin())).andExpect(status().isForbidden());
        }
        mvc.perform(put(API + "/1/publication").with(user("viewer").roles("USER")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(PAGE + "/1/publication").with(user("viewer").roles("USER")).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(API).with(csrf())).andExpect(status().isUnauthorized());
    }

    private long create() throws Exception {
        String location =
                createApi(VALID)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.title").value("Новый фильм"))
                        .andExpect(jsonPath("$.published").value(false))
                        .andReturn()
                        .getResponse()
                        .getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private ResultActions createApi(String body) throws Exception {
        return mvc.perform(
                post(API)
                        .with(admin())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    private ResultActions publication(long id, boolean published) throws Exception {
        return mvc.perform(
                put(API + "/" + id + "/publication")
                        .with(admin())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"published\":" + published + "}"));
    }

    private MockHttpServletRequestBuilder movieForm(
            String target, String title, String duration, String published) {
        return movieForm(target, title, duration, published, "Драма");
    }

    private MockHttpServletRequestBuilder movieForm(
            String target, String title, String duration, String published, String genre) {
        return post(target)
                .with(admin())
                .with(csrf())
                .param("title", title)
                .param("description", "Описание")
                .param("genre", genre)
                .param("durationMinutes", duration)
                .param("ageRating", "12")
                .param("published", published);
    }

    private static RequestPostProcessor admin() {
        return user("movie-admin").roles("ADMIN");
    }
}
