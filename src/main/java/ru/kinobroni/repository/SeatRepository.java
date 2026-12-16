package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.kinobroni.domain.Seat;

import java.util.List;

/** Предоставляет места постоянной схемы зала. */
public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findAllByHallIdOrderByRowNumberAscSeatNumberAsc(long hallId);
}
