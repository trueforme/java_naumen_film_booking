package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.kinobroni.domain.User;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLogin(String login);
}
