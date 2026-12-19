package com.webhooks.service;

import com.webhooks.core.SsrfGuard;
import com.webhooks.repo.EndpointRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class EndpointService {
    public record CreatedEndpoint(long id, String url, String secret, String status, List<String> eventTypes) {}

    private final EndpointRepository endpoints;
    private final SsrfGuard ssrf;
    private final SecureRandom random = new SecureRandom();

    public EndpointService(EndpointRepository endpoints, SsrfGuard ssrf) {
        this.endpoints = endpoints;
        this.ssrf = ssrf;
    }

    /** Throws SsrfException if the URL is not allowed. */
    @Transactional
    public CreatedEndpoint create(long clientId, String url, String secret, List<String> eventTypes) {
        ssrf.validate(url);
        String s = (secret == null || secret.isBlank()) ? generateSecret() : secret;
        long id = endpoints.insert(clientId, url, s);
        List<String> types = List.copyOf(new LinkedHashSet<>(eventTypes));
        for (String t : types) {
            endpoints.addSubscription(id, t);
        }
        return new CreatedEndpoint(id, url, s, "ACTIVE", types);
    }

    private String generateSecret() {
        byte[] b = new byte[24];
        random.nextBytes(b);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
