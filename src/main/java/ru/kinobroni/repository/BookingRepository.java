package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Booking;

public interface BookingRepository extends JpaRepository<Booking, Long> {
}
