package ru.kinobroni.web.api;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Стабильный JSON-формат страницы без внутренних полей Spring Data.
 *
 * @param <T> тип элементов представления
 * @param content содержимое файла
 * @param number публичный номер
 * @param size размер страницы
 * @param totalElements общее количество элементов
 * @param totalPages общее количество страниц
 */
public record PageResponse<T>(
        List<T> content, int number, int size, long totalElements, int totalPages) {

    public PageResponse {
        content = List.copyOf(content);
    }

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
