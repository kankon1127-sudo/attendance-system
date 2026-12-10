package com.wkrepo.system.exception;

/**
 * 日程調整の編集で、回答済みの候補日時やメンバーを削除しようとした。
 * 画面で「すでに N 人が回答しています」と確認してから、confirmed=true で再送する。
 */
public class ScheduleConfirmationRequiredException extends RuntimeException {

    /** 削除する候補日時に回答している人数 */
    private final long optionAnswerCount;
    /** 参加対象から外れて回答が削除される人数 */
    private final long removedMemberAnswerCount;

    public ScheduleConfirmationRequiredException(long optionAnswerCount, long removedMemberAnswerCount) {
        super("schedule.confirm.required");
        this.optionAnswerCount = optionAnswerCount;
        this.removedMemberAnswerCount = removedMemberAnswerCount;
    }

    public long getOptionAnswerCount() {
        return optionAnswerCount;
    }

    public long getRemovedMemberAnswerCount() {
        return removedMemberAnswerCount;
    }
}
