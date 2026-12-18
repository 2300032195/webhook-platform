package com.webhooks.web;

import com.webhooks.core.SsrfException;
import com.webhooks.domain.EndpointView;
import com.webhooks.repo.EndpointRepository;
import com.webhooks.security.CurrentClient;
import com.webhooks.service.EndpointService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/endpoints")
public class EndpointController {

    public record CreateEndpointRequest(
            @NotBlank @Size(max = 500) String url,
            @Size(min = 8, max = 100) String secret,
            @NotEmpty List<@NotBlank @Size(max = 100) String> eventTypes) {}

    private final EndpointService service;
    private final EndpointRepository endpoints;

    public EndpointController(EndpointService service, EndpointRepository endpoints) {
        this.service = service;
        this.endpoints = endpoints;
    }

    /** The response contains the signing secret. If you omit "secret", one is generated. Store it. */
    @PostMapping
    public ResponseEntity<EndpointService.CreatedEndpoint> create(@Valid @RequestBody CreateEndpointRequest req) {
        try {
            var created = service.create(CurrentClient.id(), req.url(), req.secret(), req.eventTypes());
            return ResponseEntity.status(HttpStatus.CREATED).body(created);
        } catch (SsrfException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping
    public List<EndpointView> list() {
        return endpoints.listByClient(CurrentClient.id());
    }

    @PostMapping("/{id}/resume")
    public ResponseEntity<Void> resume(@PathVariable long id) {
        if (!endpoints.resume(id, CurrentClient.id())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "endpoint not found");
        }
        return ResponseEntity.noContent().build();
    }
}
