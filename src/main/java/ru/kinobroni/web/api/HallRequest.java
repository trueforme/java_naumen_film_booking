package ru.kinobroni.web.api;

import java.util.List;

public record HallRequest(String name, List<Integer> seatsPerRow) {
}
