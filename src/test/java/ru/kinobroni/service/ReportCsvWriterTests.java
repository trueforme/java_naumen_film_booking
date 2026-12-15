package ru.kinobroni.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.BookingStatus;
import ru.kinobroni.domain.Hall;
import ru.kinobroni.domain.Movie;
import ru.kinobroni.domain.Screening;
import ru.kinobroni.domain.ScreeningSeat;
import ru.kinobroni.domain.Seat;
import ru.kinobroni.domain.User;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

class ReportCsvWriterTests {

    @Test
    void preservesBomEscapingFormulaProtectionAndFixedPrice() {
        byte[] content = ReportCsvWriter.writeCsv(List.of(bookingItem()));
        assertThat(content).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        String csv = new String(content, 3, content.length - 3, StandardCharsets.UTF_8);
        assertThat(csv)
                .contains("\"Номер бронирования\",\"Статус\"")
                .contains("\"'=Фильм, опасный\"")
                .contains("1,2,300.00\r\n");
    }

    @Test
    void createsHeaderOnlyCsvForEmptyPeriod() {
        byte[] content = ReportCsvWriter.writeCsv(List.of());
        assertThat(new String(content, StandardCharsets.UTF_8).lines()).hasSize(1);
    }

    private BookingItem bookingItem() {
        User viewer = new User();
        viewer.setLogin("viewer");
        Movie movie = new Movie();
        movie.setTitle("=Фильм, опасный");
        Hall hall = new Hall();
        hall.setName("Первый зал");
        Screening screening = new Screening();
        screening.setMovie(movie);
        screening.setHall(hall);
        screening.setStartsAt(Instant.parse("2030-02-10T10:00:00Z"));
        Seat seat = new Seat();
        seat.setRowNumber(1);
        seat.setSeatNumber(2);
        ScreeningSeat screeningSeat = new ScreeningSeat();
        screeningSeat.setSeat(seat);
        Booking booking = new Booking();
        booking.setUser(viewer);
        booking.setScreening(screening);
        booking.setNumber(UUID.fromString("00000000-0000-0000-0000-000000000007"));
        booking.setStatus(BookingStatus.ACTIVE);
        booking.setCreatedAt(Instant.parse("2030-01-15T10:00:00Z"));
        BookingItem item = new BookingItem();
        item.setBooking(booking);
        item.setScreeningSeat(screeningSeat);
        item.setPrice(new BigDecimal("300.00"));
        return item;
    }
}
