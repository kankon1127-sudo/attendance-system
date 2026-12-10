package com.wkrepo.system.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 日程調整：候補日時の一括入力（T13） */
class ScheduleOptionParserTest {

    /** 2026/12/10（木） */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    @Test
    void t13ParsesOpenEndedAndRangeLines() {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse("12/18(金) 19:00~\n12/19(土) 18:00~20:00", TODAY);

        assertThat(result.errors()).isEmpty();
        assertThat(result.options()).containsExactly(
                new ScheduleOptionParser.Parsed(LocalDateTime.of(2026, 12, 18, 19, 0), null),
                new ScheduleOptionParser.Parsed(LocalDateTime.of(2026, 12, 19, 18, 0), LocalDateTime.of(2026, 12, 19, 20, 0)));
    }

    @Test
    void t13DateWithoutYearIsTheNearestFutureDate() {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse("12/10 19:00\n12/9 19:00\n1/8 12:00", TODAY);

        assertThat(result.options()).extracting(ScheduleOptionParser.Parsed::start).containsExactly(
                LocalDateTime.of(2026, 12, 10, 19, 0),   // 今日は今年
                LocalDateTime.of(2027, 12, 9, 19, 0),    // 昨日は来年
                LocalDateTime.of(2027, 1, 8, 12, 0));
    }

    @Test
    void weekdayMustMatchTheDate() {
        // 需求文档の例「12/18(木)」は 2026 年では金曜日
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse("12/18(木) 19:00~", TODAY);

        assertThat(result.options()).isEmpty();
        assertThat(result.errors()).singleElement().satisfies(error -> {
            assertThat(error.lineNumber()).isEqualTo(1);
            assertThat(error.messageKey()).isEqualTo("schedule.parse.error.weekday");
        });
    }

    @Test
    void acceptsFullWidthYearAndChineseWeekdays() {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse(
                "１２／１８（金）　１９：００～２１：００\n2027/01/08(周五) 19:00〜\n12-19(六) 9:30 - 11:00", TODAY);

        assertThat(result.errors()).isEmpty();
        assertThat(result.options()).containsExactly(
                new ScheduleOptionParser.Parsed(LocalDateTime.of(2026, 12, 18, 19, 0), LocalDateTime.of(2026, 12, 18, 21, 0)),
                new ScheduleOptionParser.Parsed(LocalDateTime.of(2027, 1, 8, 19, 0), null),
                new ScheduleOptionParser.Parsed(LocalDateTime.of(2026, 12, 19, 9, 30), LocalDateTime.of(2026, 12, 19, 11, 0)));
    }

    @Test
    void reportsEachBadLineAndSkipsBlankLines() {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse(
                "\n来週のどこか\n2/30 19:00\n12/20 25:00\n12/20 19:00~18:00\n  \n12/21 19:00", TODAY);

        assertThat(result.options()).extracting(ScheduleOptionParser.Parsed::start)
                .containsExactly(LocalDateTime.of(2026, 12, 21, 19, 0));
        assertThat(result.errors()).extracting(ScheduleOptionParser.LineError::lineNumber).containsExactly(2, 3, 4, 5);
        assertThat(result.errors()).extracting(ScheduleOptionParser.LineError::messageKey).containsExactly(
                "schedule.parse.error.format", "schedule.parse.error.date",
                "schedule.parse.error.time", "schedule.error.optionEndBeforeStart");
    }

    @Test
    void leapDayWithoutYearGoesToTheNextLeapYear() {
        ScheduleOptionParser.Result result = ScheduleOptionParser.parse("2/29 10:00", TODAY);

        assertThat(result.options()).extracting(ScheduleOptionParser.Parsed::start)
                .containsExactly(LocalDateTime.of(2028, 2, 29, 10, 0));
    }
}
