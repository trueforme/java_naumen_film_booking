package ru.kinobroni.web.admin;

import java.math.BigDecimal;

public record ScreeningEditForm(
        Long hallId, String startsAt, BigDecimal price, Long expectedVersion) {}
