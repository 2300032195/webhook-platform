package com.webhooks.dev;

import com.webhooks.repo.ClientRepository;
import com.webhooks.repo.EndpointRepository;
import com.webhooks.util.Hashing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Dev profile only: one test client, one endpoint (http://localhost:9090/hook) subscribed to order.paid.
 * Safe to run on every start (does nothing if the data already exists).
 */
@Component
@Profile("dev")
public class DevDataSeeder implements ApplicationRunner {
    public static final String DEV_API_KEY = "dev-api-key-change-me";
    public static final String DEV_SECRET = "dev-secret";
    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);

    private final ClientRepository clients;
    private final EndpointRepository endpoints;

    public DevDataSeeder(ClientRepository clients, EndpointRepository endpoints) {
        this.clients = clients;
        this.endpoints = endpoints;
    }

    @Override
    public void run(ApplicationArguments args) {
        String hash = Hashing.sha256Hex(DEV_API_KEY);
        long clientId = clients.findIdByKeyHash(hash).orElseGet(() -> clients.create("dev-client", hash));
        String url = "http://localhost:9090/hook";
        if (!endpoints.existsForClientWithUrl(clientId, url)) {
            long endpointId = endpoints.insert(clientId, url, DEV_SECRET);
            endpoints.addSubscription(endpointId, "order.paid");
        }
        log.info("DEV seed ready: X-Api-Key = {}, endpoint secret = {}, admin login = admin / admin123",
                DEV_API_KEY, DEV_SECRET);
    }
}
