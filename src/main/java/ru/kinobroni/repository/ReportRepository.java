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

/** Управляет очередью отчётов, их метаданными и готовыми файлами. */
public interface ReportRepository extends JpaRepository<Report, Long> {

    String METADATA =
            """
            select r.id, u.login as "requestedBy", r.parameters ->> 'from' as "periodFrom",
                   r.parameters ->> 'to' as "periodTo", r.status, r.created_at as "createdAt",
                   r.completed_at as "completedAt", coalesce(octet_length(r.content), 0) as "sizeBytes",
                   (r.status = 'READY' and r.content is not null) as "downloadAvailable"
            from reports r join users u on u.id = r.requested_by
            """;

    @Query(
            value = METADATA + " order by r.created_at desc, r.id desc",
            countQuery = "select count(*) from reports",
            nativeQuery = true)
    Page<ReportMetadataRepository> findMetadata(Pageable pageable);

    @Query(value = METADATA + " where r.id = :id", nativeQuery = true)
    Optional<ReportMetadataRepository> findMetadataById(@Param("id") long id);

    @EntityGraph(attributePaths = "requestedBy")
    @Query(
            "select report from Report report where report.id = :id and report.status = READY and report.content is not null")
    Optional<Report> findDownloadableById(@Param("id") long id);

    // Transaction-scoped lock shared by all report producers, not by workers.
    @Query(value = "select 1 from pg_advisory_xact_lock(20261215, 12)", nativeQuery = true)
    int lockQueueAdmission();

    @Query(
            value = "select count(*) from reports where status in ('PENDING', 'PROCESSING')",
            nativeQuery = true)
    long countActive();

    @Query(
            value =
                    """
            with claimed as (
                update reports set status = 'PROCESSING', started_at = statement_timestamp()
                where id = (select id from reports where status = 'PENDING'
                            order by id limit 1 for update skip locked)
                returning id
            ) select id from claimed
            """,
            nativeQuery = true)
    Optional<Long> claimNext();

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
                    and (started_at is null or started_at <= statement_timestamp() - interval '5 minutes')
                order by started_at, id limit 100 for update skip locked
            )
            update reports set status = 'FAILED', content = null, completed_at = statement_timestamp()
            where id in (select id from abandoned)
            """,
            nativeQuery = true)
    int failAbandoned();

    /** Проекция метаданных отчёта без загрузки двоичного содержимого. */
    interface ReportMetadataRepository {
        long getId();

        String getRequestedBy();

        String getPeriodFrom();

        String getPeriodTo();

        String getStatus();

        Instant getCreatedAt();

        Instant getCompletedAt();

        int getSizeBytes();

        boolean getDownloadAvailable();
    }
}
