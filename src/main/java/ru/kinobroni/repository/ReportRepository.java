package ru.kinobroni.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.kinobroni.domain.Report;

public interface ReportRepository extends JpaRepository<Report, Long> {
}
