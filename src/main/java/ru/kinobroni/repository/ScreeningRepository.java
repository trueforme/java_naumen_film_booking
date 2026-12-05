package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Screening;

public interface ScreeningRepository extends JpaRepository<Screening, Long> {

    boolean existsByHallId(long hallId);
}
