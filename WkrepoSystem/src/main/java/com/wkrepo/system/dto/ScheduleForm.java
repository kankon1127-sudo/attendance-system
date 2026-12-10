package com.wkrepo.system.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 日程調整の新規作成・編集フォーム（画面の入力そのまま。検証と変換は ScheduleService）。
 * 候補日時は、既存の行は id だけ（日時は変更しない。削除のみ）、新しい行は日付・開始・終了を持つ。
 */
public class ScheduleForm {

    private String title;
    private String description;
    /** 回答締切日（yyyy-MM-dd、空なら締切なし） */
    private String deadline;
    /** ALL / SELECTED */
    private String targetType = "ALL";
    private List<Long> targetUserIds = new ArrayList<>();
    private List<OptionRow> options = new ArrayList<>();
    /** 回答済みの候補日時・メンバーを削除してよいと確認済み */
    private boolean confirmed;
    /** ゲスト用リンク（アカウントのない人がリンクから回答する）を有効にする。既定は無効 */
    private boolean guestEnabled;

    public boolean isGuestEnabled() {
        return guestEnabled;
    }

    public void setGuestEnabled(boolean guestEnabled) {
        this.guestEnabled = guestEnabled;
    }

    public static class OptionRow {
        private Long id;
        /** yyyy-MM-dd */
        private String date;
        /** HH:mm */
        private String start;
        /** HH:mm（任意） */
        private String end;

        public OptionRow() {
        }

        public OptionRow(Long id, String date, String start, String end) {
            this.id = id;
            this.date = date;
            this.start = start;
            this.end = end;
        }

        public static OptionRow existing(Long id) {
            return new OptionRow(id, null, null, null);
        }

        public boolean isBlank() {
            return id == null && isEmpty(date) && isEmpty(start) && isEmpty(end);
        }

        private static boolean isEmpty(String value) {
            return value == null || value.isBlank();
        }

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public String getDate() {
            return date;
        }

        public void setDate(String date) {
            this.date = date;
        }

        public String getStart() {
            return start;
        }

        public void setStart(String start) {
            this.start = start;
        }

        public String getEnd() {
            return end;
        }

        public void setEnd(String end) {
            this.end = end;
        }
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

    public String getDeadline() {
        return deadline;
    }

    public void setDeadline(String deadline) {
        this.deadline = deadline;
    }

    public String getTargetType() {
        return targetType;
    }

    public void setTargetType(String targetType) {
        this.targetType = targetType;
    }

    public List<Long> getTargetUserIds() {
        return targetUserIds;
    }

    public void setTargetUserIds(List<Long> targetUserIds) {
        this.targetUserIds = targetUserIds == null ? new ArrayList<>() : targetUserIds;
    }

    public List<OptionRow> getOptions() {
        return options;
    }

    public void setOptions(List<OptionRow> options) {
        this.options = options == null ? new ArrayList<>() : options;
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public void setConfirmed(boolean confirmed) {
        this.confirmed = confirmed;
    }
}
