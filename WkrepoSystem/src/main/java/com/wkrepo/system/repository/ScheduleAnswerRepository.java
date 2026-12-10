package com.wkrepo.system.repository;

import com.wkrepo.system.entity.ScheduleAnswer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ScheduleAnswerRepository extends JpaRepository<ScheduleAnswer, Long> {

    List<ScheduleAnswer> findByResponseIdIn(Collection<Long> responseIds);

    List<ScheduleAnswer> findByResponseId(Long responseId);

    /** 候補日時を削除する前の確認用：その候補日時に回答した人数 */
    long countByOptionId(Long optionId);

    @Modifying
    @Query("DELETE FROM ScheduleAnswer a WHERE a.optionId = :optionId")
    int deleteByOptionId(@Param("optionId") Long optionId);

    @Modifying
    @Query("DELETE FROM ScheduleAnswer a WHERE a.responseId = :responseId")
    int deleteByResponseId(@Param("responseId") Long responseId);

    /** イベント削除時：そのイベントの回答の明細をまとめて消す */
    @Modifying
    @Query("DELETE FROM ScheduleAnswer a WHERE a.responseId IN"
            + " (SELECT r.id FROM ScheduleResponse r WHERE r.eventId = :eventId)")
    int deleteByEventId(@Param("eventId") Long eventId);
}
