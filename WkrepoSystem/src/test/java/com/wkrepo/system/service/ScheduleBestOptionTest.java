package com.wkrepo.system.service;

import com.wkrepo.system.entity.ScheduleAnswer;
import com.wkrepo.system.enums.ScheduleAnswerValue;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.wkrepo.system.enums.ScheduleAnswerValue.MAYBE;
import static com.wkrepo.system.enums.ScheduleAnswerValue.NO;
import static com.wkrepo.system.enums.ScheduleAnswerValue.OK;
import static org.assertj.core.api.Assertions.assertThat;

/** 日程調整：最適な日時の判定（T1〜T3） */
class ScheduleBestOptionTest {

    private static final long A = 1L;
    private static final long B = 2L;
    private static final long C = 3L;

    @Test
    void t1OnlyTheOptionWithFewerNoAndMoreMaybeIsBest() {
        // 4 人：A = 3○1△、B = 3○1×、C = 2○2△
        List<ScheduleAnswer> answers = new ArrayList<>();
        answers.addAll(person(101, OK, OK, OK));
        answers.addAll(person(102, OK, OK, MAYBE));
        answers.addAll(person(103, OK, OK, MAYBE));
        answers.addAll(person(104, MAYBE, NO, OK));

        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(List.of(A, B, C), answers);

        assertThat(tallies.get(A)).isEqualTo(new ScheduleBestOption.Tally(A, 3, 1, 0));
        assertThat(tallies.get(B)).isEqualTo(new ScheduleBestOption.Tally(B, 3, 0, 1));
        assertThat(tallies.get(C)).isEqualTo(new ScheduleBestOption.Tally(C, 2, 2, 0));
        assertThat(ScheduleBestOption.best(tallies.values())).containsExactly(A);
    }

    @Test
    void t2SameCountsAreBothBest() {
        // 2 つの日時がどちらも 3○1△0×
        List<ScheduleAnswer> answers = new ArrayList<>();
        answers.addAll(person(101, OK, OK));
        answers.addAll(person(102, OK, OK));
        answers.addAll(person(103, OK, MAYBE));
        answers.addAll(person(104, MAYBE, OK));

        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(List.of(A, B), answers);

        assertThat(ScheduleBestOption.best(tallies.values())).containsExactlyInAnyOrder(A, B);
    }

    @Test
    void t3NoAnswersMeansNoBest() {
        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(List.of(A, B, C), List.of());

        assertThat(tallies.values()).allMatch(tally -> tally.answered() == 0);
        assertThat(ScheduleBestOption.best(tallies.values())).isEmpty();
    }

    @Test
    void fewerNoWinsBeforeMoreMaybe() {
        // A = 2○0△1×、B = 2○0△0×（1 人は B を未回答＝後から追加された候補）→ × が少ない B
        List<ScheduleAnswer> answers = List.of(
                new ScheduleAnswer(101L, A, OK), new ScheduleAnswer(101L, B, OK),
                new ScheduleAnswer(102L, A, OK), new ScheduleAnswer(102L, B, OK),
                new ScheduleAnswer(103L, A, NO));

        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(List.of(A, B), answers);

        assertThat(ScheduleBestOption.best(tallies.values())).containsExactly(B);
    }

    @Test
    void answersForDeletedOptionsAreIgnored() {
        List<ScheduleAnswer> answers = List.of(new ScheduleAnswer(101L, 99L, OK), new ScheduleAnswer(101L, A, MAYBE));

        Map<Long, ScheduleBestOption.Tally> tallies = ScheduleBestOption.tally(List.of(A), answers);

        assertThat(tallies).containsOnlyKeys(A);
        assertThat(tallies.get(A).maybe()).isEqualTo(1);
    }

    /** 1 人分の回答（候補 A, B, C … の順） */
    private static List<ScheduleAnswer> person(long responseId, ScheduleAnswerValue... values) {
        List<ScheduleAnswer> answers = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            answers.add(new ScheduleAnswer(responseId, (long) (i + 1), values[i]));
        }
        return answers;
    }
}
