package com.wkrepo.system.service;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 候補日時の一括入力（1 行 1 件）を解析する。DB を使わない純粋な処理。
 * <pre>
 *   12/18(木) 19:00~          → 終了なし
 *   12/19(金) 18:00~20:00     → 18:00〜20:00
 *   2027/1/8 19:00            → 年あり
 * </pre>
 * 年を省略した場合は「今日以降で最も近い日付」（今日も含む）。曜日を書いた場合は日付と合わなければエラー。
 * 全角の数字・記号、～・〜・- の区切りも受け付ける。空行は無視する。
 */
public final class ScheduleOptionParser {

    /** 年（任意）・月・日・曜日（任意）・開始・終了（任意） */
    private static final Pattern LINE = Pattern.compile(
            "^(?:(\\d{4})[/.-])?(\\d{1,2})[/.-](\\d{1,2})\\s*(?:\\(([^)]{1,4})\\))?\\s*"
                    + "(\\d{1,2}):(\\d{2})\\s*(?:[~〜\\-–—]\\s*(?:(\\d{1,2}):(\\d{2}))?)?$");

    /** 曜日の表記（日本語・中国語・英語の略称） */
    private static final Map<String, DayOfWeek> WEEKDAYS = Map.ofEntries(
            Map.entry("月", DayOfWeek.MONDAY), Map.entry("火", DayOfWeek.TUESDAY), Map.entry("水", DayOfWeek.WEDNESDAY),
            Map.entry("木", DayOfWeek.THURSDAY), Map.entry("金", DayOfWeek.FRIDAY), Map.entry("土", DayOfWeek.SATURDAY),
            Map.entry("日", DayOfWeek.SUNDAY), Map.entry("天", DayOfWeek.SUNDAY),
            Map.entry("一", DayOfWeek.MONDAY), Map.entry("二", DayOfWeek.TUESDAY), Map.entry("三", DayOfWeek.WEDNESDAY),
            Map.entry("四", DayOfWeek.THURSDAY), Map.entry("五", DayOfWeek.FRIDAY), Map.entry("六", DayOfWeek.SATURDAY),
            Map.entry("mon", DayOfWeek.MONDAY), Map.entry("tue", DayOfWeek.TUESDAY), Map.entry("wed", DayOfWeek.WEDNESDAY),
            Map.entry("thu", DayOfWeek.THURSDAY), Map.entry("fri", DayOfWeek.FRIDAY), Map.entry("sat", DayOfWeek.SATURDAY),
            Map.entry("sun", DayOfWeek.SUNDAY));

    private ScheduleOptionParser() {
    }

    /** 解析できた候補日時（終了は null あり） */
    public record Parsed(LocalDateTime start, LocalDateTime end) {
    }

    /** 解析できなかった行（行番号は 1 始まり） */
    public record LineError(int lineNumber, String line, String messageKey) {
    }

    public record Result(List<Parsed> options, List<LineError> errors) {
    }

    public static Result parse(String text, LocalDate today) {
        List<Parsed> options = new ArrayList<>();
        List<LineError> errors = new ArrayList<>();
        if (text == null) {
            return new Result(options, errors);
        }
        String[] lines = text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i].strip();
            if (raw.isEmpty()) {
                continue;
            }
            try {
                options.add(parseLine(raw, today));
            } catch (LineException e) {
                errors.add(new LineError(i + 1, raw, e.messageKey));
            }
        }
        return new Result(options, errors);
    }

    private static Parsed parseLine(String raw, LocalDate today) {
        // NFKC：全角の数字・記号・括弧・～ を半角にする（〜 U+301C はそのまま。パターン側で受け付ける）
        String line = Normalizer.normalize(raw, Normalizer.Form.NFKC).replaceAll("\\s+", " ");
        Matcher m = LINE.matcher(line);
        if (!m.matches()) {
            throw new LineException("schedule.parse.error.format");
        }
        int month = Integer.parseInt(m.group(2));
        int day = Integer.parseInt(m.group(3));
        LocalDate date;
        try {
            date = m.group(1) != null
                    ? LocalDate.of(Integer.parseInt(m.group(1)), month, day)
                    : nearestFuture(month, day, today);
        } catch (DateTimeException e) {
            throw new LineException("schedule.parse.error.date");
        }
        if (m.group(4) != null) {
            DayOfWeek written = weekday(m.group(4));
            if (written == null) {
                throw new LineException("schedule.parse.error.format");
            }
            if (written != date.getDayOfWeek()) {
                throw new LineException("schedule.parse.error.weekday");
            }
        }
        LocalTime start = time(m.group(5), m.group(6));
        LocalTime end = m.group(7) == null ? null : time(m.group(7), m.group(8));
        if (end != null && !end.isAfter(start)) {
            throw new LineException("schedule.error.optionEndBeforeStart");
        }
        return new Parsed(date.atTime(start), end == null ? null : date.atTime(end));
    }

    /** 年を省略した日付：今年のその日が今日より前なら来年。2/29 が今年にない場合も来年以降を探す */
    private static LocalDate nearestFuture(int month, int day, LocalDate today) {
        for (int year = today.getYear(); year <= today.getYear() + 4; year++) {
            try {
                LocalDate candidate = LocalDate.of(year, month, day);
                if (!candidate.isBefore(today)) {
                    return candidate;
                }
            } catch (DateTimeException e) {
                if (month < 1 || month > 12 || day < 1 || day > 31) {
                    throw e;
                }
                // 2/29 など、その年に存在しない日付は次の年を試す
            }
        }
        throw new DateTimeException("no such date");
    }

    private static DayOfWeek weekday(String text) {
        String value = text.strip().toLowerCase();
        if (value.startsWith("星期")) {
            value = value.substring(2);
        } else if (value.startsWith("周") || value.startsWith("週")) {
            value = value.substring(1);
        }
        return WEEKDAYS.get(value);
    }

    private static LocalTime time(String hour, String minute) {
        try {
            return LocalTime.of(Integer.parseInt(hour), Integer.parseInt(minute));
        } catch (DateTimeException e) {
            throw new LineException("schedule.parse.error.time");
        }
    }

    private static final class LineException extends RuntimeException {
        private final String messageKey;

        LineException(String messageKey) {
            super(messageKey, null, false, false);
            this.messageKey = messageKey;
        }
    }
}
