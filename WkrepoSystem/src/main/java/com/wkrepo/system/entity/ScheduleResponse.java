package com.wkrepo.system.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

/**
 * 日程調整の回答（1 人 1 イベント 1 行）。社員は user_id、ゲストは guest_name のどちらか一方を持つ。
 * 一意制約の列が NULL の行どうしは重複とみなされないので、社員とゲストの行が混在しても問題ない。
 */
@Entity
@Table(name = "schedule_responses", uniqueConstraints = {
        @UniqueConstraint(name = "uk_schedule_response_user", columnNames = {"event_id", "user_id"}),
        @UniqueConstraint(name = "uk_schedule_response_guest", columnNames = {"event_id", "guest_name"})
})
public class ScheduleResponse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false)
    private Long eventId;

    /** 回答した社員（users.id）。ゲストなら null */
    @Column(name = "user_id")
    private Long userId;

    /** ゲストの名前。社員なら null */
    @Column(name = "guest_name", length = 30)
    private String guestName;

    /** ゲストが自分の回答を修正するためのトークン。社員なら null */
    @Column(name = "guest_edit_token", unique = true, length = 64)
    private String guestEditToken;

    @Column(length = 200)
    private String comment;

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

    public boolean isGuest() {
        return userId == null;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getEventId() {
        return eventId;
    }

    public void setEventId(Long eventId) {
        this.eventId = eventId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getGuestName() {
        return guestName;
    }

    public void setGuestName(String guestName) {
        this.guestName = guestName;
    }

    public String getGuestEditToken() {
        return guestEditToken;
    }

    public void setGuestEditToken(String guestEditToken) {
        this.guestEditToken = guestEditToken;
    }

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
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
}
