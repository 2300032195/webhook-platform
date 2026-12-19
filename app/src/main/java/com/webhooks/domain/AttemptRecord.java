package com.webhooks.domain;

import java.time.Instant;

public record AttemptRecord(int attemptNo, Integer responseCode, int latencyMs, String error, Instant at) {}
