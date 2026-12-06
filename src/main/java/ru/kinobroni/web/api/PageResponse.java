package ru.kinobroni.web.api;

import java.util.List;
import org.springframework.data.domain.Page;

/** Стабильный JSON-формат страницы без внутренних полей Spring Data. */
public record PageResponse<T>(List<T> content, int number, int size, long totalElements, int totalPages) {

    public PageResponse {
        content = List.copyOf(content);
    }

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
