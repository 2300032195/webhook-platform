package com.webhooks.core;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffCalculatorTest {

    private final BackoffCalculator calc = new BackoffCalculator(5, 3600, new Random(42));

    @Test
    void firstRetryIsBetweenHalfAndFullBase() {
        for (int i = 0; i < 200; i++) {
            Duration d = calc.delay(0);
            assertThat(d.toMillis()).isBetween(2500L, 5000L);
        }
    }

    @Test
    void neverExceedsTheCap() {
        for (int i = 0; i < 200; i++) {
            assertThat(calc.delay(30).toMillis()).isLessThanOrEqualTo(3_600_000L);
        }
    }

    @Test
    void delaysGrowOnAverage() {
        double avg0 = average(0);
        double avg3 = average(3);
        assertThat(avg3).isGreaterThan(avg0 * 4);
    }

    @Test
    void jitterSpreadsTheDelays() {
        long distinct = java.util.stream.IntStream.range(0, 100)
                .mapToLong(i -> calc.delay(2).toMillis()).distinct().count();
        assertThat(distinct).isGreaterThan(50);
    }

    private double average(int attempt) {
        double sum = 0;
        for (int i = 0; i < 1000; i++) {
            sum += calc.delay(attempt).toMillis();
        }
        return sum / 1000;
    }
}
