package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.ScreeningSeat;

import java.util.Collection;
import java.util.List;

public interface ScreeningSeatRepository extends JpaRepository<ScreeningSeat, Long> {

    @Query(
            """
            select ss from ScreeningSeat ss join fetch ss.seat s
            where ss.screening.id = :screeningId
            order by s.rowNumber, s.seatNumber
            """)
    List<ScreeningSeat> findLayout(@Param("screeningId") long screeningId);

    List<ScreeningSeat> findAllByScreeningIdAndIdIn(long screeningId, Collection<Long> ids);

    @Modifying(flushAutomatically = true)
    @Query(
            """
            update ScreeningSeat ss set ss.currentBookingItem = null
            where ss.screening.id = :screeningId and ss.currentBookingItem.id in
                (select i.id from BookingItem i where i.booking.id = :bookingId)
            """)
    void clearBookingAssignments(
            @Param("screeningId") long screeningId, @Param("bookingId") long bookingId);

    @Modifying
    @Query(
            """
            update ScreeningSeat seat set seat.currentBookingItem = null
            where seat.screening.id = :screeningId and seat.currentBookingItem is not null
            """)
    void clearCurrentAssignments(@Param("screeningId") long screeningId);
}
