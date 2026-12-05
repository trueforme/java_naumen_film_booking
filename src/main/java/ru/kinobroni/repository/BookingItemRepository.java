package ru.kinobroni.repository;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.kinobroni.domain.BookingItem;

public interface BookingItemRepository extends JpaRepository<BookingItem, Long> {

    @Query("""
            select i from BookingItem i
            join fetch i.screeningSeat ss
            join fetch ss.seat s
            where i.booking.id in :bookingIds
            order by i.booking.id, s.rowNumber, s.seatNumber
            """)
    List<BookingItem> findAllForBookings(@Param("bookingIds") Collection<Long> bookingIds);
}
