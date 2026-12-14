package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.BookingItem;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

public interface BookingItemRepository extends JpaRepository<BookingItem, Long> {

    @Query(
            """
            select i from BookingItem i
            join fetch i.screeningSeat ss
            join fetch ss.seat s
            where i.booking.id in :bookingIds
            order by i.booking.id, s.rowNumber, s.seatNumber
            """)
    List<BookingItem> findAllForBookings(@Param("bookingIds") Collection<Long> bookingIds);

    @Query("select i.screeningSeat.id from BookingItem i where i.booking.id = :bookingId")
    List<Long> findSeatIds(@Param("bookingId") long bookingId);

    @Modifying
    @Query(
            value =
                    """
            insert into booking_items (booking_id, screening_seat_id, screening_id, price)
            select :bookingId, ss.id, ss.screening_id, :price
            from screening_seats ss
            where ss.screening_id = :screeningId and ss.id in (:seatIds)
            """,
            nativeQuery = true)
    int insertForSeats(
            @Param("bookingId") long bookingId,
            @Param("screeningId") long screeningId,
            @Param("price") BigDecimal price,
            @Param("seatIds") Collection<Long> seatIds);

    @Query(
            """
            select i.booking.id as bookingId, count(i) as seatCount, sum(i.price) as totalPrice
            from BookingItem i where i.booking.id in :bookingIds group by i.booking.id
            """)
    List<BookingTotals> findTotals(@Param("bookingIds") Collection<Long> bookingIds);

    interface BookingTotals {
        long getBookingId();

        long getSeatCount();

        BigDecimal getTotalPrice();
    }
}
