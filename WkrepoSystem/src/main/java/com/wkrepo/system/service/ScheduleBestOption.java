package com.wkrepo.system.service;

import com.wkrepo.system.entity.ScheduleAnswer;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 日程調整の集計と「最適な日時」の判定（DB を使わない純粋な計算）。
 * 比較の順：○ が多い → × が少ない → △ が多い。すべて同じなら並んで最適。回答が 1 件もなければ最適なし。
 */
public final class ScheduleBestOption {

    /** ○・△・× の比較順（先頭ほど良い） */
    private static final Comparator<Tally> BETTER_FIRST = Comparator
            .comparingInt(Tally::ok).reversed()
            .thenComparingInt(Tally::no)
            .thenComparing(Comparator.comparingInt(Tally::maybe).reversed());

    private ScheduleBestOption() {
    }

    /** 候補日時ごとの ○・△・× の人数 */
    public record Tally(Long optionId, int ok, int maybe, int no) {

        public int answered() {
            return ok + maybe + no;
        }
    }

    /**
     * 候補日時ごとに人数を数える（候補日時の順を保つ）。候補日時にない明細（削除済みなど）は無視する。
     */
    public static Map<Long, Tally> tally(List<Long> optionIds, Collection<ScheduleAnswer> answers) {
        Map<Long, int[]> counts = new LinkedHashMap<>();
        optionIds.forEach(id -> counts.put(id, new int[3]));
        for (ScheduleAnswer answer : answers) {
            int[] count = counts.get(answer.getOptionId());
            if (count != null && answer.getAnswer() != null) {
                count[answer.getAnswer().ordinal()]++;
            }
        }
        Map<Long, Tally> result = new LinkedHashMap<>();
        counts.forEach((id, count) -> result.put(id, new Tally(id, count[0], count[1], count[2])));
        return result;
    }

    /** 最適な候補日時の ID（並びは複数）。誰も回答していなければ空 */
    public static Set<Long> best(Collection<Tally> tallies) {
        if (tallies.stream().allMatch(tally -> tally.answered() == 0)) {
            return Set.of();
        }
        Tally top = tallies.stream().min(BETTER_FIRST).orElseThrow();
        return tallies.stream()
                .filter(tally -> BETTER_FIRST.compare(tally, top) == 0)
                .map(Tally::optionId)
                .collect(Collectors.toUnmodifiableSet());
    }
}
