package ru.kinobroni.web.api;

import java.time.LocalDate;

public record ReportRequest(LocalDate from, LocalDate to) {}
