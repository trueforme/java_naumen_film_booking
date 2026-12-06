package ru.kinobroni.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.ScreeningStatus;
import ru.kinobroni.service.dto.BookingView;
import ru.kinobroni.service.dto.HallLayout;
import ru.kinobroni.service.dto.HallSummary;

public final class AdminTestData {

    private AdminTestData() {
    }

    public static HallLayout hall(boolean archived) {
        return hall(archived, false);
    }

    public static HallLayout hall(boolean archived, boolean hasScreenings) {
        return new HallLayout(new HallSummary(1, "Зал <script>bad()</script>", archived, archived || hasScreenings), List.of(
                new HallLayout.Row(1, List.of(new HallLayout.SeatPosition(11, 1),
                        new HallLayout.SeatPosition(12, 2))),
                new HallLayout.Row(2, List.of(new HallLayout.SeatPosition(13, 1)))));
    }

    public static BookingView booking() {
        return new BookingView(7, UUID.fromString("00000000-0000-0000-0000-000000000007"),
                BookingStatus.CANCELLED, Instant.parse("2029-12-01T10:00:00Z"),
                Instant.parse("2029-12-01T11:00:00Z"), "Отмена <b>пользователем</b>",
                new BookingView.UserInfo(3, "viewer"),
                new BookingView.ScreeningInfo(4, "Фильм <script>bad()</script>", "Первый зал",
                        Instant.parse("2030-01-01T10:00:00Z"), Instant.parse("2030-01-01T11:30:00Z"),
                        ScreeningStatus.CANCELLED),
                List.of(new BookingView.BookedSeat(11, 1, 1, new BigDecimal("300.00"))),
                new BigDecimal("300.00"));
    }
}
