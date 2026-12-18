package com.webhooks.service;

public record IngestResult(long eventId, boolean duplicate) {}
