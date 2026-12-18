package com.webhooks.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentClient {
    private CurrentClient() {}

    /** The id of the API client authenticated by ApiKeyFilter. */
    public static long id() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !(a.getPrincipal() instanceof Long id)) {
            throw new IllegalStateException("No authenticated client");
        }
        return id;
    }
}
