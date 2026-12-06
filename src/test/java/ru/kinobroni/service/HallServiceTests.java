package ru.kinobroni.service;

import jakarta.persistence.EntityManager;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.service.dto.HallLayout;
import ru.kinobroni.service.dto.HallSummary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
@Transactional
class HallServiceTests {

    @Autowired
    private HallService service;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @Test
    void createsHallWithNumberedRowsAndSeats() {
        HallLayout created = service.createHall("  Малый зал  ", List.of(2, 3));
        entityManager.flush();
        entityManager.clear();

        HallLayout loaded = service.getLayout(created.hall().id());
        assertThat(loaded).isEqualTo(created);
        assertThat(loaded.hall().name()).isEqualTo("Малый зал");
        assertThat(loaded.hall().archived()).isFalse();
        assertThat(loaded.rows()).extracting(HallLayout.Row::number).containsExactly(1, 2);
        assertThat(loaded.rows().get(0).seats()).extracting(HallLayout.SeatPosition::number)
                .containsExactly(1, 2);
        assertThat(loaded.rows().get(1).seats()).extracting(HallLayout.SeatPosition::number)
                .containsExactly(1, 2, 3);
        assertThat(seatIds(loaded)).hasSize(5).doesNotHaveDuplicates().allMatch(id -> id > 0);
    }

    @Test
    void acceptsNameAtUnicodeColumnLimit() {
        String name = "🎬".repeat(100);
        HallLayout created = service.createHall(name, List.of(1));
        entityManager.flush();
        entityManager.clear();

        assertThat(service.getLayout(created.hall().id()).hall().name()).isEqualTo(name);
    }

    @Test
    void acceptsMaximumRowsAndSeatsPerRow() {
        HallLayout rows = service.createHall("Много рядов", Collections.nCopies(100, 1));
        HallLayout seats = service.createHall("Длинный ряд", List.of(100));
        assertThat(rows.rows()).hasSize(100);
        assertThat(seats.rows().getFirst().seats()).hasSize(100);
    }

    @Test
    void replacesLayoutBeforeScreeningsExist() {
        HallLayout original = service.createHall("Зал", List.of(2, 2));
        HallLayout updated = service.updateHall(original.hall().id(), " Новый зал ", List.of(3));
        entityManager.flush();
        entityManager.clear();

        assertThat(service.getLayout(original.hall().id())).isEqualTo(updated);
        assertThat(updated.hall().name()).isEqualTo("Новый зал");
        assertThat(updated.rows()).hasSize(1);
        assertThat(updated.rows().getFirst().seats()).extracting(HallLayout.SeatPosition::number)
                .containsExactly(1, 2, 3);
        assertThat(seatIds(updated)).doesNotContainAnyElementsOf(seatIds(original));
    }

    @Test
    void keepsSeatIdsWhenLayoutDoesNotChange() {
        HallLayout original = service.createHall("Зал", List.of(2, 3));
        HallLayout updated = service.updateHall(original.hall().id(), "Зал", List.of(2, 3));

        assertThat(updated).isEqualTo(original);
    }

    @ParameterizedTest
    @EnumSource(ScreeningStatus.class)
    void rejectsLayoutChangesAfterAnyScreening(ScreeningStatus status) {
        HallLayout original = service.createHall("Зал", List.of(2, 2));
        createScreening(original.hall().id(), status);

        assertThat(service.getLayout(original.hall().id()).hall().editingLocked()).isTrue();
        assertThat(service.listHalls(false).getFirst().editingLocked()).isTrue();

        assertThatIllegalStateException()
                .isThrownBy(() -> service.updateHall(original.hall().id(), "Другое название", List.of(3)))
                .withMessageContaining("созданы сеансы");
        assertThat(service.getLayout(original.hall().id()).rows()).isEqualTo(original.rows());
        assertThat(service.getLayout(original.hall().id()).hall().name()).isEqualTo(original.hall().name());
    }

    @ParameterizedTest
    @EnumSource(ScreeningStatus.class)
    void rejectsRenamingHallWithScreenings(ScreeningStatus status) {
        HallLayout original = service.createHall("Зал", List.of(2, 3));
        createScreening(original.hall().id(), status);

        assertThatIllegalStateException()
                .isThrownBy(() -> service.updateHall(original.hall().id(), "Большой зал", List.of(2, 3)))
                .withMessageContaining("уже созданы сеансы");
        entityManager.flush();
        entityManager.clear();

        HallLayout updated = service.getLayout(original.hall().id());
        assertThat(updated.hall().name()).isEqualTo("Зал");
        assertThat(updated.rows()).isEqualTo(original.rows());
    }

    @Test
    void archivesHallWithoutRemovingItsHistory() {
        HallLayout original = service.createHall("Янтарный", List.of(2));
        HallLayout active = service.createHall("Алмазный", List.of(1));
        createScreening(original.hall().id(), ScreeningStatus.SCHEDULED);

        HallSummary archived = service.archiveHall(original.hall().id());
        assertThat(service.archiveHall(original.hall().id())).isEqualTo(archived);
        entityManager.flush();
        entityManager.clear();

        HallLayout loaded = service.getLayout(original.hall().id());
        assertThat(loaded.hall().archived()).isTrue();
        assertThat(loaded.rows()).isEqualTo(original.rows());
        assertThat(service.listHalls(false)).extracting(HallSummary::id)
                .contains(active.hall().id()).doesNotContain(original.hall().id());
        assertThat(service.listHalls(true)).extracting(HallSummary::name)
                .containsExactly("Алмазный", "Янтарный");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM screenings WHERE hall_id = ?",
                Long.class, original.hall().id())).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(ScreeningStatus.class)
    void restoresHallWithoutRemovingHistoryOrUnlockingEditing(ScreeningStatus status) {
        HallLayout original = service.createHall("Зал", List.of(2, 3));
        createScreening(original.hall().id(), status);
        service.archiveHall(original.hall().id());

        HallSummary restored = service.restoreHall(original.hall().id());
        assertThat(service.restoreHall(original.hall().id())).isEqualTo(restored);
        entityManager.flush();
        entityManager.clear();

        HallLayout loaded = service.getLayout(original.hall().id());
        assertThat(loaded.hall().archived()).isFalse();
        assertThat(loaded.hall().editingLocked()).isTrue();
        assertThat(loaded.rows()).isEqualTo(original.rows());
        assertThat(service.listHalls(false)).extracting(HallSummary::id).contains(original.hall().id());
        assertThat(jdbc.queryForObject("SELECT status FROM screenings WHERE hall_id = ?",
                String.class, original.hall().id())).isEqualTo(status.name());
    }

    @Test
    void rejectsEditingArchivedHall() {
        HallLayout original = service.createHall("Зал", List.of(2));
        service.archiveHall(original.hall().id());

        assertThatIllegalStateException()
                .isThrownBy(() -> service.updateHall(original.hall().id(), "Новое имя", List.of(3)))
                .withMessageContaining("Архивный зал");
        assertThat(service.getLayout(original.hall().id()).rows()).isEqualTo(original.rows());
        assertThat(service.getLayout(original.hall().id()).hall().name()).isEqualTo("Зал");
    }

    @Test
    void renamesHallBeforeScreeningsWithoutChangingSeats() {
        HallLayout original = service.createHall("Зал", List.of(2, 3));

        service.updateHall(original.hall().id(), " Новое название ", List.of(2, 3));
        entityManager.flush();
        entityManager.clear();

        HallLayout updated = service.getLayout(original.hall().id());
        assertThat(updated.hall().name()).isEqualTo("Новое название");
        assertThat(updated.hall().editingLocked()).isFalse();
        assertThat(updated.rows()).isEqualTo(original.rows());
    }

    @Test
    void rejectsInvalidUpdateWithoutChangingHall() {
        HallLayout original = service.createHall("Зал", List.of(2));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.updateHall(original.hall().id(), "Новое имя", List.of(0)));
        assertThat(service.getLayout(original.hall().id())).isEqualTo(original);
    }

    @Test
    void reportsMissingHall() {
        long missingId = Long.MAX_VALUE;
        assertThatThrownBy(() -> service.getLayout(missingId)).isInstanceOf(HallNotFoundException.class);
        assertThatThrownBy(() -> service.updateHall(missingId, "Зал", List.of(1)))
                .isInstanceOf(HallNotFoundException.class);
        assertThatThrownBy(() -> service.archiveHall(missingId)).isInstanceOf(HallNotFoundException.class);
        assertThatThrownBy(() -> service.restoreHall(missingId)).isInstanceOf(HallNotFoundException.class);
    }

    private List<Long> seatIds(HallLayout layout) {
        return layout.rows().stream().flatMap(row -> row.seats().stream())
                .map(HallLayout.SeatPosition::id).toList();
    }

    private void createScreening(long hallId, ScreeningStatus status) {
        Long movieId = jdbc.queryForObject("""
                INSERT INTO movies(title, description, genre, duration_minutes, age_rating)
                VALUES ('Фильм', 'Описание', 'Драма', 90, 12) RETURNING id
                """, Long.class);
        Long screeningId = jdbc.queryForObject("""
                INSERT INTO screenings(movie_id, hall_id, starts_at, ends_at, price, status)
                VALUES (?, ?, '2030-01-01 10:00:00+00', '2030-01-01 11:30:00+00', 300, ?)
                RETURNING id
                """, Long.class, movieId, hallId, status.name());
        jdbc.update("""
                INSERT INTO screening_seats(screening_id, seat_id, hall_id)
                SELECT ?, id, hall_id FROM seats WHERE hall_id = ?
                """, screeningId, hallId);
    }
}
