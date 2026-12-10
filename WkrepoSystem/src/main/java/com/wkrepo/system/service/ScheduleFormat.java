package com.wkrepo.system.service;

import com.wkrepo.system.entity.ScheduleOption;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * 日程調整の日時の表示（画面から ${@scheduleFormat.option(option, #locale)} などで使う）。
 * 例：12/18(金) 19:00〜20:00、中国語は 12/18(周五) 19:00〜。今年以外は年も付ける。
 */
@Component("scheduleFormat")
public class ScheduleFormat {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    public String option(ScheduleOption option, Locale locale) {
        return range(option.getStartAt(), option.getEndAt(), locale, LocalDate.now(ScheduleService.ZONE).getYear());
    }

    /** 通知文に入れる確定日時（終了がなければ「〜」を付けない）。例：12/18(金) 19:00、12/19(土) 18:00〜20:00 */
    public String decided(ScheduleOption option, Locale locale) {
        int currentYear = LocalDate.now(ScheduleService.ZONE).getYear();
        return date(option.getStartAt().toLocalDate(), locale, currentYear) + " " + option.getStartAt().format(TIME)
                + (option.getEndAt() == null ? "" : "〜" + option.getEndAt().format(TIME));
    }

    /** 締切（日付のみ） */
    public String deadline(LocalDateTime deadlineAt, Locale locale) {
        return deadlineAt == null ? "" : date(deadlineAt.toLocalDate(), locale, LocalDate.now(ScheduleService.ZONE).getYear());
    }

    static String range(LocalDateTime start, LocalDateTime end, Locale locale, int currentYear) {
        return date(start.toLocalDate(), locale, currentYear) + " " + start.format(TIME) + "〜"
                + (end == null ? "" : end.format(TIME));
    }

    static String date(LocalDate date, Locale locale, int currentYear) {
        String day = (date.getYear() == currentYear ? "" : date.getYear() + "/") + date.getMonthValue() + "/" + date.getDayOfMonth();
        return day + "(" + date.getDayOfWeek().getDisplayName(TextStyle.SHORT, locale == null ? Locale.JAPANESE : locale) + ")";
    }
}
