package ru.kinobroni.web.api;

import java.util.List;

/**
 * Запрос на создание или изменение зала и его рядов.
 *
 * @param name значение компонента
 * @param seatsPerRow значение компонента
 */
public record HallRequest(String name, List<Integer> seatsPerRow) {}
