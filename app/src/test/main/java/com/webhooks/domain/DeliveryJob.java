package com.webhooks.domain;

/** Everything the worker needs to make one delivery attempt. */
public record DeliveryJob(long id, long eventId, long endpointId, int attemptCount, String status,
                          String url, String secret, String eventType, String payload) {}
