package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleEvent;
import com.wkrepo.system.enums.ScheduleTargetType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ScheduleEventRepository extends JpaRepository<ScheduleEvent, Long> {

    Optional<ScheduleEvent> findByGuestToken(String guestToken);

    /** 本人が見られるイベント：自分が作成したもの、全社員向け、指定メンバーに自分が含まれるもの */
    @Query("SELECT e FROM ScheduleEvent e WHERE e.creatorId = :userId OR e.targetType = :all"
            + " OR EXISTS (SELECT t.id FROM ScheduleTarget t WHERE t.eventId = e.id AND t.userId = :userId)"
            + " ORDER BY e.createdAt DESC, e.id DESC")
    List<ScheduleEvent> findVisibleTo(@Param("userId") Long userId, @Param("all") ScheduleTargetType all);

    List<ScheduleEvent> findAllByOrderByCreatedAtDescIdDesc();
}
