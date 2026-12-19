package com.webhooks.core;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Random;

/** Exponential backoff with jitter. Random is a constructor parameter so tests can control it. */
@Component
public class BackoffCalculator {
    private final double baseSeconds;
    private final double capSeconds;
    private final Random rnd;

    @Autowired
    public BackoffCalculator(@Value("${webhooks.retry.base-seconds:5}") double baseSeconds,
                             @Value("${webhooks.retry.cap-seconds:3600}") double capSeconds) {
        this(baseSeconds, capSeconds, new Random());
    }

    public BackoffCalculator(double baseSeconds, double capSeconds, Random rnd) {
        this.baseSeconds = baseSeconds;
        this.capSeconds = capSeconds;
        this.rnd = rnd;
    }

    /** attempt = 0 for the first retry. */
    public Duration delay(int attempt) {
        double exp = Math.min(capSeconds, baseSeconds * Math.pow(2, attempt));
        double jitter = 0.5 + rnd.nextDouble() * 0.5; // between 0.5 and 1.0
        return Duration.ofMillis((long) (exp * jitter * 1000));
    }
}
