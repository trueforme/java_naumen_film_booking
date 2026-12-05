package ru.kinobroni;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;

/** Отдельная PostgreSQL для интеграционных тестов. */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfiguration {

    /** Контейнер с жизненным циклом тестового Spring-контекста. */
    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> postgresContainer() {
        return new PostgreSQLContainer<>("postgres:17-alpine");
    }
}
