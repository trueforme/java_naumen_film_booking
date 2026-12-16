package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import ru.kinobroni.domain.Role;
import ru.kinobroni.domain.User;

import java.util.Optional;

/** Выполняет поиск пользователей по нормализованному логину и роли. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByLogin(String login);

    boolean existsByRole(Role role);
}
