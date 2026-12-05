package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.ScreeningSeat;

public interface ScreeningSeatRepository extends JpaRepository<ScreeningSeat, Long> {
}
