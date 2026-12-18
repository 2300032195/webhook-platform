package com.webhooks.core;

public class SsrfException extends RuntimeException {
    public SsrfException(String message) {
        super(message);
    }
}
