package ru.kinobroni.repository;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.kinobroni.domain.Screening;

public interface ScreeningRepository extends JpaRepository<Screening, Long> {

    boolean existsByHallId(long hallId);

    @Query("select distinct s.hall.id from Screening s where s.hall.id in :hallIds")
    List<Long> findHallIdsWithScreenings(@Param("hallIds") Collection<Long> hallIds);
}
