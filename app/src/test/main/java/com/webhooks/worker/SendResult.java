package com.webhooks.worker;

public record SendResult(Integer statusCode, int latencyMs, String error) {

    public boolean success() {
        return statusCode != null && statusCode >= 200 && statusCode < 300;
    }

    public static SendResult failure(String error) {
        return new SendResult(null, 0, error);
    }
}
