package com.webhooks.web;

import com.webhooks.security.JwtService;
import com.webhooks.service.ClientService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/admin")
public class AdminController {

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    public record LoginResponse(String token, long expiresInSeconds) {}

    public record CreateClientRequest(@NotBlank @Size(max = 100) String name) {}

    private final JwtService jwt;
    private final ClientService clients;
    private final PasswordEncoder encoder;
    private final String username;
    private final String passwordHash;

    public AdminController(JwtService jwt, ClientService clients, PasswordEncoder encoder,
                           @Value("${webhooks.admin.username:admin}") String username,
                           @Value("${webhooks.admin.password-hash:}") String passwordHash,
                           @Value("${webhooks.admin.password:}") String plainPassword) {
        this.jwt = jwt;
        this.clients = clients;
        this.encoder = encoder;
        this.username = username;
        if (passwordHash == null || passwordHash.isBlank()) {
            if (plainPassword == null || plainPassword.isBlank()) {
                throw new IllegalStateException(
                        "Admin password not configured. Set ADMIN_PASSWORD_HASH (BCrypt) or ADMIN_PASSWORD, "
                                + "or run with the dev profile: --spring.profiles.active=dev");
            }
            passwordHash = encoder.encode(plainPassword);
        }
        this.passwordHash = passwordHash;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest req) {
        boolean userOk = username.equals(req.username());
        boolean passOk = encoder.matches(req.password(), passwordHash); // always run, so timing does not leak the username
        if (!userOk || !passOk) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "bad credentials");
        }
        return new LoginResponse(jwt.issue(username), jwt.ttlSeconds());
    }

    /** Creates a producer. The plain API key is shown once, only its hash is stored. */
    @PostMapping("/clients")
    public ResponseEntity<ClientService.CreatedClient> createClient(@Valid @RequestBody CreateClientRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(clients.create(req.name()));
    }
}
