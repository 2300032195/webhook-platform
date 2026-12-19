package com.webhooks.domain;

import java.time.Instant;

public record DeliverySummary(long id, long eventId, long endpointId, String status,
                              int attemptCount, Instant nextAttemptAt) {}
