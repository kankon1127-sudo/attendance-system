package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScheduleResponseRepository extends JpaRepository<ScheduleResponse, Long> {

    List<ScheduleResponse> findByEventIdOrderByCreatedAtAscIdAsc(Long eventId);

    /** 一覧画面の回答人数用 */
    List<ScheduleResponse> findByEventIdIn(Collection<Long> eventIds);

    Optional<ScheduleResponse> findByEventIdAndUserId(Long eventId, Long userId);

    Optional<ScheduleResponse> findByGuestEditToken(String guestEditToken);

    boolean existsByEventIdAndGuestName(Long eventId, String guestName);

    @Modifying
    @Query("DELETE FROM ScheduleResponse r WHERE r.eventId = :eventId")
    int deleteByEventId(@Param("eventId") Long eventId);
}
