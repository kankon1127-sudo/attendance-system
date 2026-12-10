package com.wkrepo.system.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 日程調整の入力エラー。項目名（title / options / options[2] など）ごとにメッセージキーと引数を持ち、
 * 画面では該当する入力欄の下に表示する。
 */
public class ScheduleValidationException extends RuntimeException {

    /** 1 項目分のエラー */
    public record FieldError(String messageKey, Object[] args) {
    }

    private final Map<String, FieldError> errors;

    public ScheduleValidationException(Map<String, FieldError> errors) {
        super("schedule.error.validation");
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<>(errors));
    }

    public static ScheduleValidationException of(String field, String messageKey, Object... args) {
        return new ScheduleValidationException(Map.of(field, new FieldError(messageKey, args)));
    }

    public Map<String, FieldError> getErrors() {
        return errors;
    }
}
