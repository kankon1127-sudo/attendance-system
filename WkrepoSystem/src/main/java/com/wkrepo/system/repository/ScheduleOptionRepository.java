package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleOption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ScheduleOptionRepository extends JpaRepository<ScheduleOption, Long> {

    List<ScheduleOption> findByEventIdOrderBySortOrderAscIdAsc(Long eventId);

    List<ScheduleOption> findByEventIdIn(Collection<Long> eventIds);

    @Modifying
    @Query("DELETE FROM ScheduleOption o WHERE o.eventId = :eventId")
    int deleteByEventId(@Param("eventId") Long eventId);
}
