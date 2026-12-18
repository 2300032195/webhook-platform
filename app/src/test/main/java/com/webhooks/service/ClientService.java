package com.webhooks.service;

import com.webhooks.repo.ClientRepository;
import com.webhooks.util.Hashing;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;

@Service
public class ClientService {
    public record CreatedClient(long id, String name, String apiKey) {}

    private final ClientRepository clients;
    private final SecureRandom random = new SecureRandom();

    public ClientService(ClientRepository clients) {
        this.clients = clients;
    }

    /** The plain key is returned once. Only its SHA-256 hash is stored. */
    public CreatedClient create(String name) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        long id = clients.create(name, Hashing.sha256Hex(key));
        return new CreatedClient(id, name, key);
    }
}
