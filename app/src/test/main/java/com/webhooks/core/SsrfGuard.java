package com.webhooks.core;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * Blocks endpoints that point at the server's own network (localhost, private ranges, cloud metadata).
 * Called when an endpoint is created AND again right before every send.
 * Known limit: DNS can change between this check and the actual connection (DNS rebinding).
 * A production system would pin the resolved IP for the connection.
 */
@Component
public class SsrfGuard {
    private final boolean enabled;

    public SsrfGuard(@Value("${webhooks.ssrf.enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    public void validate(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new SsrfException("Invalid URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new SsrfException("Only http and https URLs are allowed");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new SsrfException("URL must contain a host");
        }
        if (!enabled) {
            return;
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new SsrfException("Host cannot be resolved: " + host);
        }
        for (InetAddress a : addresses) {
            if (isBlocked(a)) {
                throw new SsrfException("Address not allowed: " + a.getHostAddress());
            }
        }
    }

    static boolean isBlocked(InetAddress a) {
        if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                || a.isAnyLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (b.length == 16 && (b[0] & 0xFE) == 0xFC) return true;                    // IPv6 unique local fc00::/7
        if (b.length == 4 && (b[0] & 0xFF) == 100 && (b[1] & 0xC0) == 64) return true; // 100.64.0.0/10 (CGNAT)
        return false;
    }
}
