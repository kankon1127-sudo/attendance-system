package com.wkrepo.system.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** ゲストの送信回数の制限：同じ IP から 1 分間に 10 回まで */
class GuestRateLimiterTest {

    /** 時刻を進められる時計 */
    private static final class MutableClock extends Clock {
        private long millis = 1_000_000L;

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        void advanceSeconds(long seconds) {
            millis += seconds * 1000;
        }
    }

    @Test
    void allowsTenPerMinutePerIp() {
        MutableClock clock = new MutableClock();
        GuestRateLimiter limiter = new GuestRateLimiter(10, clock);

        for (int i = 0; i < 10; i++) {
            assertThat(limiter.tryAcquire("203.0.113.1")).isTrue();
            clock.advanceSeconds(1);
        }
        assertThat(limiter.tryAcquire("203.0.113.1")).isFalse();
        assertThat(limiter.tryAcquire("203.0.113.2")).isTrue();   // 別の IP は別に数える

        clock.advanceSeconds(50);   // 最初の 1 回から 60 秒経過 → 1 回分空く
        assertThat(limiter.tryAcquire("203.0.113.1")).isTrue();
        assertThat(limiter.tryAcquire("203.0.113.1")).isFalse();
    }

    @Test
    void rejectedAttemptsAreNotCounted() {
        MutableClock clock = new MutableClock();
        GuestRateLimiter limiter = new GuestRateLimiter(2, clock);
        limiter.tryAcquire("ip");
        limiter.tryAcquire("ip");
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("ip")).isFalse();
        }

        clock.advanceSeconds(60);

        assertThat(limiter.tryAcquire("ip")).isTrue();
        assertThat(limiter.tryAcquire("ip")).isTrue();
    }
}
