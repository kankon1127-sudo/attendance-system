package com.wkrepo.system.entity;

import com.wkrepo.system.enums.ScheduleStatus;
import com.wkrepo.system.enums.ScheduleTargetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 日程調整のイベント（1 件 1 行）。勤怠のテーブルとは独立している。
 * 日時はすべて日本時間（Asia/Tokyo）の壁時計の値で保存する。
 */
@Entity
@Table(name = "schedule_events", indexes = @Index(columnList = "creator_id"))
public class ScheduleEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String title;

    @Column(length = 1000)
    private String description;

    /** 作成者（users.id） */
    @Column(name = "creator_id", nullable = false)
    private Long creatorId;

    /** 回答の締切（日本時間）。null なら締切なし */
    @Column(name = "deadline_at")
    private LocalDateTime deadlineAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 10)
    private ScheduleTargetType targetType = ScheduleTargetType.ALL;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ScheduleStatus status = ScheduleStatus.OPEN;

    /** 確定した候補日時（schedule_options.id）。状態が DECIDED のときだけ入る */
    @Column(name = "decided_option_id")
    private Long decidedOptionId;

    @Column(name = "guest_enabled", nullable = false)
    private boolean guestEnabled;

    /** ゲスト用リンクのトークン（推測できない乱数。再発行すると古いリンクは無効） */
    @Column(name = "guest_token", unique = true, length = 64)
    private String guestToken;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getCreatorId() {
        return creatorId;
    }

    public void setCreatorId(Long creatorId) {
        this.creatorId = creatorId;
    }

    public LocalDateTime getDeadlineAt() {
        return deadlineAt;
    }

    public void setDeadlineAt(LocalDateTime deadlineAt) {
        this.deadlineAt = deadlineAt;
    }

    public ScheduleTargetType getTargetType() {
        return targetType;
    }

    public void setTargetType(ScheduleTargetType targetType) {
        this.targetType = targetType;
    }

    public ScheduleStatus getStatus() {
        return status;
    }

    public void setStatus(ScheduleStatus status) {
        this.status = status;
    }

    public Long getDecidedOptionId() {
        return decidedOptionId;
    }

    public void setDecidedOptionId(Long decidedOptionId) {
        this.decidedOptionId = decidedOptionId;
    }

    public boolean isGuestEnabled() {
        return guestEnabled;
    }

    public void setGuestEnabled(boolean guestEnabled) {
        this.guestEnabled = guestEnabled;
    }

    public String getGuestToken() {
        return guestToken;
    }

    public void setGuestToken(String guestToken) {
        this.guestToken = guestToken;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public boolean isOpen() {
        return status == ScheduleStatus.OPEN;
    }
}
