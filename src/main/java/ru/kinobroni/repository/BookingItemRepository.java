package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.BookingItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Хранит позиции бронирований и предоставляет агрегаты для отчётности. */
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
    List<BookingTotalsRepository> findTotals(@Param("bookingIds") Collection<Long> bookingIds);

    /** Проекция суммы и числа мест для одной брони. */
    interface BookingTotalsRepository {
        long getBookingId();

        long getSeatCount();

        BigDecimal getTotalPrice();
    }

    @Query(
            """
            select item from BookingItem item
            join fetch item.booking booking
            join fetch booking.user
            join fetch booking.screening screening
            join fetch screening.movie
            join fetch screening.hall
            join fetch item.screeningSeat screeningSeat
            join fetch screeningSeat.seat seat
            where booking.createdAt >= :from and booking.createdAt < :to
            order by booking.createdAt, booking.id, seat.rowNumber, seat.seatNumber
            """)
    List<BookingItem> findAllForReport(@Param("from") Instant from, @Param("to") Instant to);
}
