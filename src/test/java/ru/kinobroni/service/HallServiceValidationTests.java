package ru.kinobroni.service;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.kinobroni.repository.HallRepository;
import ru.kinobroni.repository.ScreeningRepository;
import ru.kinobroni.repository.SeatRepository;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class HallServiceValidationTests {

    @Mock
    private HallRepository halls;

    @Mock
    private SeatRepository seats;

    @Mock
    private ScreeningRepository screenings;

    private HallService service;

    @BeforeEach
    void setUp() {
        service = new HallService(halls, seats, screenings);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void rejectsMissingName(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> service.createHall(name, List.of(2)));
        verifyNoInteractions(halls, seats, screenings);
    }

    @ParameterizedTest
    @MethodSource("longNames")
    void rejectsNameLongerThanDatabaseColumn(String name) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.createHall(name, List.of(2)));
        verifyNoInteractions(halls, seats, screenings);
    }

    private static Stream<String> longNames() {
        return Stream.of("а".repeat(101), "🎬".repeat(101));
    }

    @ParameterizedTest
    @MethodSource("invalidLayouts")
    void rejectsInvalidLayoutBeforeSaving(List<Integer> rowSizes) {
        assertThatIllegalArgumentException().isThrownBy(() -> service.createHall("Зал", rowSizes));
        verifyNoInteractions(halls, seats, screenings);
    }

    private static Stream<List<Integer>> invalidLayouts() {
        return Stream.of(null, List.of(), List.of(0), List.of(-1), Arrays.asList(2, null),
                List.of(101), Collections.nCopies(101, 1), List.of(Integer.MAX_VALUE));
    }
}
