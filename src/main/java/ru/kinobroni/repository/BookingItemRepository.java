package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.BookingItem;

public interface BookingItemRepository extends JpaRepository<BookingItem, Long> {
}
