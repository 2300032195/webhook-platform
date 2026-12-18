package com.webhooks.domain;

import java.util.List;

public record EndpointView(long id, String url, String status, int consecutiveFailures, List<String> eventTypes) {}
