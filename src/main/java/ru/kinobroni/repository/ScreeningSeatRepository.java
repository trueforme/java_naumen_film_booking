package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.ScreeningSeat;

public interface ScreeningSeatRepository extends JpaRepository<ScreeningSeat, Long> {

    @Modifying
    @Query(
            """
            update ScreeningSeat seat set seat.currentBookingItem = null
            where seat.screening.id = :screeningId and seat.currentBookingItem is not null
            """)
    void clearCurrentAssignments(@Param("screeningId") long screeningId);
}
