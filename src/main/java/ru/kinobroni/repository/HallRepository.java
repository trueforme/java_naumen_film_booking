package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Hall;

public interface HallRepository extends JpaRepository<Hall, Long> {
}
