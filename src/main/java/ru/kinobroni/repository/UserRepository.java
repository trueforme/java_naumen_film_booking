package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.kinobroni.domain.User;

import java.util.Optional;

/** Доступ к учётным записям. */
public interface UserRepository extends JpaRepository<User, Long> {

    /** Находит учётную запись по нормализованному логину. */
    Optional<User> findByLogin(String login);
}
