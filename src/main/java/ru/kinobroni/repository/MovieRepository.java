package ru.kinobroni.repository;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Movie;

import java.util.Optional;

/** Выполняет поиск фильмов для каталога и административного интерфейса. */
public interface MovieRepository extends JpaRepository<Movie, Long> {

    Page<Movie> findAllByPublishedTrueOrderByTitleAscIdAsc(Pageable pageable);

    Optional<Movie> findByIdAndPublishedTrue(long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Movie m where m.id = :id")
    Optional<Movie> findByIdForUpdate(@Param("id") long id);
}
