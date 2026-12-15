package ru.kinobroni.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Booking;
import ru.kinobroni.domain.BookingStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Предоставляет операции поиска и блокировки бронирований. */
public interface BookingRepository extends JpaRepository<Booking, Long> {

    @EntityGraph(attributePaths = {"user", "screening.movie", "screening.hall"})
    @Query("select b from Booking b")
    Page<Booking> findAllForAdmin(Pageable pageable);

    @EntityGraph(attributePaths = {"user", "screening.movie", "screening.hall"})
    Optional<Booking> findForAdminById(long id);

    boolean existsByScreeningId(long screeningId);

    List<Booking> findAllByScreeningIdAndStatus(long screeningId, BookingStatus status);

    @EntityGraph(attributePaths = {"screening.movie", "screening.hall"})
    Page<Booking> findAllByUserLogin(String login, Pageable pageable);

    @EntityGraph(attributePaths = {"screening.movie", "screening.hall"})
    Optional<Booking> findByIdAndUserLogin(long id, String login);

    @Query("select b.screening.id from Booking b where b.id = :id and b.user.login = :login")
    Optional<Long> findOwnedScreeningId(@Param("id") long id, @Param("login") String login);

    Optional<Booking> findByUserIdAndOperationId(long userId, UUID operationId);

    @Modifying
    @Query(
            value =
                    """
            insert into bookings (user_id, screening_id, number, status, created_at, operation_id)
            values (:userId, :screeningId, :number, 'ACTIVE', :createdAt, :operationId)
            on conflict (user_id, operation_id) do nothing
            """,
            nativeQuery = true)
    int insertOperation(
            @Param("userId") long userId,
            @Param("screeningId") long screeningId,
            @Param("number") UUID number,
            @Param("createdAt") java.time.Instant createdAt,
            @Param("operationId") UUID operationId);
}
