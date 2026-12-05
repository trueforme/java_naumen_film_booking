package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Seat;

public interface SeatRepository extends JpaRepository<Seat, Long> {
}
