package ru.kinobroni.service;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingItem;
import ru.kinobroni.domain.Seat;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Кодирует строки отчёта в CSV с безопасным экранированием значений. */
final class ReportCsvWriter {

    private static final byte[] UTF_8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private ReportCsvWriter() {}

    static byte[] writeCsv(List<BookingItem> rows) {
        StringBuilder csv = new StringBuilder();
        appendText(csv, "Номер бронирования");
        appendText(csv, "Статус");
        appendText(csv, "Создано UTC");
        appendText(csv, "Отменено UTC");
        appendText(csv, "Причина отмены");
        appendText(csv, "Пользователь");
        appendText(csv, "Фильм");
        appendText(csv, "Зал");
        appendText(csv, "Начало сеанса UTC");
        appendText(csv, "Ряд");
        appendText(csv, "Место");
        appendLastText(csv, "Цена");

        for (BookingItem item : rows) {
            Booking booking = item.getBooking();
            Seat seat = item.getScreeningSeat().getSeat();
            appendText(csv, booking.getNumber().toString());
            appendText(csv, booking.getStatus().name());
            appendText(csv, booking.getCreatedAt().toString());
            appendText(
                    csv,
                    booking.getCancelledAt() == null ? "" : booking.getCancelledAt().toString());
            appendText(csv, booking.getCancellationReason());
            appendText(csv, booking.getUser().getLogin());
            appendText(csv, booking.getScreening().getMovie().getTitle());
            appendText(csv, booking.getScreening().getHall().getName());
            appendText(csv, booking.getScreening().getStartsAt().toString());
            appendNumber(csv, seat.getRowNumber());
            appendNumber(csv, seat.getSeatNumber());
            appendLastNumber(csv, item.getPrice());
        }

        byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[UTF_8_BOM.length + body.length];
        System.arraycopy(UTF_8_BOM, 0, result, 0, UTF_8_BOM.length);
        System.arraycopy(body, 0, result, UTF_8_BOM.length, body.length);
        return result;
    }

    private static void appendText(StringBuilder csv, String value) {
        appendEscaped(csv, value);
        csv.append(',');
    }

    private static void appendLastText(StringBuilder csv, String value) {
        appendEscaped(csv, value);
        csv.append("\r\n");
    }

    private static void appendNumber(StringBuilder csv, int value) {
        csv.append(value).append(',');
    }

    private static void appendLastNumber(StringBuilder csv, BigDecimal value) {
        csv.append(value.toPlainString()).append("\r\n");
    }

    private static void appendEscaped(StringBuilder csv, String value) {
        String safe = value == null ? "" : neutralizeFormula(value);
        csv.append('"').append(safe.replace("\"", "\"\"")).append('"');
    }

    private static String neutralizeFormula(String value) {
        if (value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        return first == '='
                        || first == '+'
                        || first == '-'
                        || first == '@'
                        || first == '\t'
                        || first == '\r'
                        || first == '\n'
                ? "'" + value
                : value;
    }
}
