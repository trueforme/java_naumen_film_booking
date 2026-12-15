package ru.kinobroni.repository;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Hall;

import java.util.List;
import java.util.Optional;

/** Предоставляет доступ к залам, включая блокировку при изменении схемы. */
public interface HallRepository extends JpaRepository<Hall, Long> {

    List<Hall> findAllByOrderByNameAscIdAsc();

    List<Hall> findByArchivedFalseOrderByNameAscIdAsc();

    /** Блокирует зал до конца транзакции при изменении схемы или создании сеанса. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from Hall h where h.id = :id")
    Optional<Hall> findByIdForUpdate(@Param("id") long id);
}
