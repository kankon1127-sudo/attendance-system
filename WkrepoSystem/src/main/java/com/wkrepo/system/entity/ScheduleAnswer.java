package com.wkrepo.system.entity;

import com.wkrepo.system.enums.ScheduleAnswerValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/** 回答の明細（候補日時ごとに 1 行）。行がない候補日時は「未回答」 */
@Entity
@Table(name = "schedule_answers",
        uniqueConstraints = @UniqueConstraint(columnNames = {"response_id", "option_id"}),
        indexes = @Index(columnList = "option_id"))
public class ScheduleAnswer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "response_id", nullable = false)
    private Long responseId;

    @Column(name = "option_id", nullable = false)
    private Long optionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ScheduleAnswerValue answer;

    public ScheduleAnswer() {
    }

    public ScheduleAnswer(Long responseId, Long optionId, ScheduleAnswerValue answer) {
        this.responseId = responseId;
        this.optionId = optionId;
        this.answer = answer;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getResponseId() {
        return responseId;
    }

    public void setResponseId(Long responseId) {
        this.responseId = responseId;
    }

    public Long getOptionId() {
        return optionId;
    }

    public void setOptionId(Long optionId) {
        this.optionId = optionId;
    }

    public ScheduleAnswerValue getAnswer() {
        return answer;
    }

    public void setAnswer(ScheduleAnswerValue answer) {
        this.answer = answer;
    }
}
