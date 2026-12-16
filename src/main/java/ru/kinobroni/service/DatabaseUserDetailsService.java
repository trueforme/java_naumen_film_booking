package ru.kinobroni.service;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import ru.kinobroni.repository.UserRepository;

/** Загружает учётные записи Spring Security из базы данных. */
@Service
public class DatabaseUserDetailsService implements UserDetailsService {

    private final UserRepository users;

    public DatabaseUserDetailsService(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        return users.findByLogin(LoginNormalizer.normalize(username))
                .map(
                        account ->
                                User.withUsername(account.getLogin())
                                        .password(account.getPasswordHash())
                                        .roles(account.getRole().name())
                                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Учётная запись не найдена"));
    }
}
