package ru.kinobroni.web;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;

/** Содержит единый формат отображения времени сеанса в часовом поясе UTC. */
public final class ScreeningTimeFormat {

    public static final DateTimeFormatter UTC =
            new DateTimeFormatterBuilder()
                    .appendPattern("dd.MM.yyyy HH:mm:ss")
                    .appendFraction(ChronoField.NANO_OF_SECOND, 0, 6, true)
                    .toFormatter()
                    .withZone(ZoneOffset.UTC);

    private ScreeningTimeFormat() {}
}
