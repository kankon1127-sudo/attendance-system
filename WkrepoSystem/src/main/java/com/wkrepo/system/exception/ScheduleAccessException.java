package com.wkrepo.system.exception;

/**
 * 日程調整で、見る・操作する権限がない（403）またはイベントがない（404）。
 * 画面では schedule-error.html を該当するステータスで表示する。
 */
public class ScheduleAccessException extends RuntimeException {

    private final int status;

    private ScheduleAccessException(int status, String messageKey) {
        super(messageKey);
        this.status = status;
    }

    /** 権限なし（403）。messageKey は画面に出す理由 */
    public static ScheduleAccessException forbidden(String messageKey) {
        return new ScheduleAccessException(403, messageKey);
    }

    public static ScheduleAccessException notFound() {
        return new ScheduleAccessException(404, "schedule.error.notFound");
    }

    /** ゲスト用リンク・修正用リンクが無効（トークンが違う、リンクが無効にされた、再発行された） */
    public static ScheduleAccessException guestLinkInvalid() {
        return new ScheduleAccessException(404, "schedule.guest.invalid");
    }

    /** ゲストの送信回数が多すぎる（429） */
    public static ScheduleAccessException tooManyRequests() {
        return new ScheduleAccessException(429, "schedule.guest.tooManyRequests");
    }

    public int getStatus() {
        return status;
    }
}
