package ru.kinobroni.service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import ru.kinobroni.PostgresTestConfiguration;
import ru.kinobroni.repository.SeatRepository;
import ru.kinobroni.service.dto.HallLayout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class HallServiceTransactionTests {

    @Autowired
    private HallService service;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private SeatRepository seats;

    @Test
    void rollsBackHallCreationWhenSavingSeatsFails() {
        String name = "Зал " + UUID.randomUUID();
        doThrow(new DataIntegrityViolationException("Тестовая ошибка сохранения мест"))
                .when(seats).saveAll(any());

        try {
            assertThatThrownBy(() -> service.createHall(name, List.of(2)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM halls WHERE name = ?", Long.class, name))
                    .isZero();
        } finally {
            jdbc.update("DELETE FROM seats WHERE hall_id IN (SELECT id FROM halls WHERE name = ?)", name);
            jdbc.update("DELETE FROM halls WHERE name = ?", name);
        }
    }

    @Test
    void restoresOriginalSeatsWhenReplacingLayoutFails() {
        HallLayout original = service.createHall("Зал", List.of(2));
        doThrow(new DataIntegrityViolationException("Тестовая ошибка сохранения мест"))
                .when(seats).saveAll(any());

        try {
            assertThatThrownBy(() -> service.updateHall(original.hall().id(), "Новое имя", List.of(3)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(service.getLayout(original.hall().id())).isEqualTo(original);
        } finally {
            deleteHall(original.hall().id());
        }
    }

    @Test
    void readsConsistentLayoutDuringConcurrentUpdate() throws Exception {
        HallLayout original = service.createHall("Зал", List.of(2));
        long hallId = original.hall().id();
        CountDownLatch hallRead = new CountDownLatch(1);
        CountDownLatch continueRead = new CountDownLatch(1);
        AtomicBoolean pauseFirstRead = new AtomicBoolean(true);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Answer<?> delegate = mockingDetails(seats).getMockCreationSettings().getDefaultAnswer();

        doAnswer(invocation -> {
            if (pauseFirstRead.compareAndSet(true, false)) {
                hallRead.countDown();
                assertThat(continueRead.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return delegate.answer(invocation);
        }).when(seats).findAllByHallIdOrderByRowNumberAscSeatNumberAsc(hallId);

        try {
            Future<HallLayout> reading = executor.submit(() -> service.getLayout(hallId));
            assertThat(hallRead.await(10, TimeUnit.SECONDS)).isTrue();
            HallLayout updated = service.updateHall(hallId, "Новое имя", List.of(3));
            continueRead.countDown();

            assertThat(reading.get(10, TimeUnit.SECONDS)).isEqualTo(original);
            assertThat(service.getLayout(hallId)).isEqualTo(updated);
        } finally {
            continueRead.countDown();
            executor.shutdownNow();
            try {
                assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                deleteHall(hallId);
            }
        }
    }

    private void deleteHall(long hallId) {
        jdbc.update("DELETE FROM seats WHERE hall_id = ?", hallId);
        jdbc.update("DELETE FROM halls WHERE id = ?", hallId);
    }
}
