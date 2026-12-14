package ru.kinobroni.repository;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Screening;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScreeningRepository extends JpaRepository<Screening, Long> {

    @EntityGraph(attributePaths = {"movie", "hall"})
    @Query("select s from Screening s")
    Page<Screening> findAllForAdmin(Pageable pageable);

    @EntityGraph(attributePaths = {"movie", "hall"})
    Optional<Screening> findForAdminById(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Screening s where s.id = :id")
    Optional<Screening> findByIdForUpdate(@Param("id") long id);

    @EntityGraph(attributePaths = {"movie", "hall"})
    Optional<Screening> findByIdAndMoviePublishedTrue(long id);

    boolean existsByHallId(long hallId);

    @Query("select distinct s.hall.id from Screening s where s.hall.id in :hallIds")
    List<Long> findHallIdsWithScreenings(@Param("hallIds") Collection<Long> hallIds);
}
