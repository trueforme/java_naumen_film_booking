package ru.kinobroni.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import ru.kinobroni.domain.Report;

import java.time.Instant;
import java.util.Optional;

public interface ReportRepository extends JpaRepository<Report, Long> {

    @EntityGraph(attributePaths = "requestedBy")
    Page<Report> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    @EntityGraph(attributePaths = "requestedBy")
    @Query("select report from Report report where report.id = :id")
    Optional<Report> findWithRequestedByById(@Param("id") long id);

    @Query(
            value =
                    """
            select * from reports where status = 'PENDING'
            order by id limit 1 for update skip locked
            """,
            nativeQuery = true)
    Optional<Report> lockNextPending();

    @Query(
            value =
                    """
            select * from reports where id = :id and status = 'PROCESSING'
            for update skip locked
            """,
            nativeQuery = true)
    Optional<Report> lockProcessing(@Param("id") long id);

    @Modifying
    @Query(
            value =
                    """
            update reports set status = 'FAILED', content = null, completed_at = :now
            where id = :id and status = 'PROCESSING'
            """,
            nativeQuery = true)
    void failProcessing(@Param("id") long id, @Param("now") Instant now);

    @Modifying
    @Query(
            value =
                    """
            with abandoned as (
                select id from reports where status = 'PROCESSING'
                    and (started_at is null or started_at <= :cutoff)
                order by started_at, id limit 100 for update skip locked
            )
            update reports set status = 'FAILED', content = null, completed_at = :now
            where id in (select id from abandoned)
            """,
            nativeQuery = true)
    int failAbandoned(@Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
