package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Movie;

public interface MovieRepository extends JpaRepository<Movie, Long> {
}
