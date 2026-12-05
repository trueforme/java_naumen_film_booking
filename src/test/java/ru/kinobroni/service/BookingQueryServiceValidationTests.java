package ru.kinobroni.service;

import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.kinobroni.repository.BookingItemRepository;
import ru.kinobroni.repository.BookingRepository;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class BookingQueryServiceValidationTests {

    @Mock
    private BookingRepository bookings;

    @Mock
    private BookingItemRepository items;

    private BookingQueryService service;

    @BeforeEach
    void setUp() {
        service = new BookingQueryService(bookings, items);
    }

    @ParameterizedTest
    @MethodSource("invalidPages")
    void rejectsInvalidPageBeforeQueryingDatabase(int page, int size) {
        assertThatIllegalArgumentException().isThrownBy(() -> service.listBookings(page, size));
        verifyNoInteractions(bookings, items);
    }

    private static Stream<Arguments> invalidPages() {
        return Stream.of(Arguments.of(-1, 20), Arguments.of(0, 0), Arguments.of(0, -1),
                Arguments.of(0, 101), Arguments.of(Integer.MAX_VALUE, 100));
    }
}
