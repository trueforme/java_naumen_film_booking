package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.ScreeningSeat;

import java.util.Collection;
import java.util.List;

/** Управляет снимками мест, созданными для конкретных сеансов. */
public interface ScreeningSeatRepository extends JpaRepository<ScreeningSeat, Long> {

    @Query(
            """
            select ss from ScreeningSeat ss join fetch ss.seat s
            where ss.screening.id = :screeningId
            order by s.rowNumber, s.seatNumber
            """)
    List<ScreeningSeat> findLayout(@Param("screeningId") long screeningId);

    @Query(
            """
            select distinct ss.screening.id from ScreeningSeat ss
            where ss.screening.id in :screeningIds and ss.currentBookingItem is null
            """)
    List<Long> findScreeningIdsWithFreeSeats(@Param("screeningIds") Collection<Long> screeningIds);

    @Modifying
    @Query("delete from ScreeningSeat ss where ss.screening.id = :screeningId")
    void deleteForScreening(@Param("screeningId") long screeningId);

    long countByScreeningIdAndIdIn(long screeningId, Collection<Long> ids);

    boolean existsByScreeningIdAndIdInAndCurrentBookingItemIsNotNull(
            long screeningId, Collection<Long> ids);

    @Modifying
    @Query(
            value =
                    """
            update screening_seats ss set current_booking_item_id = i.id
            from booking_items i
            where i.booking_id = :bookingId and i.screening_id = :screeningId
                and ss.id = i.screening_seat_id and ss.id in (:seatIds)
                and ss.screening_id = :screeningId and ss.current_booking_item_id is null
            """,
            nativeQuery = true)
    int assignBookingItems(
            @Param("screeningId") long screeningId,
            @Param("bookingId") long bookingId,
            @Param("seatIds") Collection<Long> seatIds);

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
