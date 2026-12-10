package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleTarget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ScheduleTargetRepository extends JpaRepository<ScheduleTarget, Long> {

    List<ScheduleTarget> findByEventId(Long eventId);

    List<ScheduleTarget> findByEventIdIn(Collection<Long> eventIds);

    boolean existsByEventIdAndUserId(Long eventId, Long userId);

    @Modifying
    @Query("DELETE FROM ScheduleTarget t WHERE t.eventId = :eventId")
    int deleteByEventId(@Param("eventId") Long eventId);

    @Modifying
    @Query("DELETE FROM ScheduleTarget t WHERE t.eventId = :eventId AND t.userId IN :userIds")
    int deleteByEventIdAndUserIdIn(@Param("eventId") Long eventId, @Param("userIds") Collection<Long> userIds);
}
