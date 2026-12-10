package com.wkrepo.system.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ゲストの送信回数の制限（既定：同じ IP から 1 分間に 10 回まで）。直近 1 分間の送信時刻を IP ごとに覚えるだけの、
 * メモリ上の簡単な実装（アプリを 1 台で動かす前提。再起動すると数え直し）。
 * IP は request.getRemoteAddr()。server.forward-headers-strategy=native（application.properties）により、
 * 内部ネットワークのプロキシ経由なら X-Forwarded-For の利用者の IP になる。
 */
@Component
public class GuestRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;
    /** これを超えたら、古いだけのエントリーを掃除する */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final int limitPerMinute;
    private final Clock clock;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    @Autowired
    public GuestRateLimiter(@Value("${app.schedule.guest-rate-limit-per-minute:10}") int limitPerMinute) {
        this(limitPerMinute, Clock.systemUTC());
    }

    GuestRateLimiter(int limitPerMinute, Clock clock) {
        this.limitPerMinute = limitPerMinute;
        this.clock = clock;
    }

    /** 1 回分を使う。上限を超えていれば false（このときは数えない） */
    public boolean tryAcquire(String key) {
        long now = clock.millis();
        if (hits.size() > CLEANUP_THRESHOLD) {
            hits.entrySet().removeIf(entry -> {
                synchronized (entry.getValue()) {
                    return entry.getValue().isEmpty() || entry.getValue().peekLast() <= now - WINDOW_MILLIS;
                }
            });
        }
        Deque<Long> times = hits.computeIfAbsent(key == null ? "" : key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst() <= now - WINDOW_MILLIS) {
                times.pollFirst();
            }
            if (times.size() >= limitPerMinute) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }
}
