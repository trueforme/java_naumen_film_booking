package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.User;

public interface UserRepository extends JpaRepository<User, Long> {
}
