package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;

import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.ScreeningSeatRepository;
import ru.kinobroni.repository.UserRepository;

import java.time.Clock;
import java.util.UUID;
import java.util.stream.LongStream;

class BookingServiceValidationTests {

    @Test
    void rejectsOversizeSelectionWithoutReadingAnyRepository() {
        var bookings = mock(BookingRepository.class);
        var items = mock(BookingItemRepository.class);
        var screenings = mock(ScreeningRepository.class);
        var seats = mock(ScreeningSeatRepository.class);
        var users = mock(UserRepository.class);
        var service =
                new BookingService(bookings, items, screenings, seats, users, Clock.systemUTC());
        var oversized = LongStream.rangeClosed(1, HallService.MAX_CAPACITY + 1).boxed().toList();

        assertThatThrownBy(() -> service.create("viewer", 1, oversized, UUID.randomUUID(), 0L))
                .isInstanceOf(InputValidationException.class)
                .hasMessageContaining("вместимость");
        verifyNoInteractions(bookings, items, screenings, seats, users);
    }
}
