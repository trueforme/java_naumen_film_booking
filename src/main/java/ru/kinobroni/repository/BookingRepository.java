package ru.kinobroni.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingStatus;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @EntityGraph(attributePaths = {"user", "screening.movie", "screening.hall"})
    @Query("select b from Booking b")
    Page<Booking> findAllForAdmin(Pageable pageable);

    @EntityGraph(attributePaths = {"user", "screening.movie", "screening.hall"})
    Optional<Booking> findForAdminById(long id);

    List<Booking> findAllByScreeningIdAndStatus(long screeningId, BookingStatus status);
}
