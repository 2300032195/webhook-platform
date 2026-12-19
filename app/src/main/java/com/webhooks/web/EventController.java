package com.webhooks.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.webhooks.security.CurrentClient;
import com.webhooks.service.IdempotencyService;
import com.webhooks.service.IngestResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/events")
public class EventController {

    public record EventRequest(@NotBlank @Size(max = 100) String type, JsonNode payload) {}

    public record EventResponse(long eventId, boolean duplicate) {}

    private final IdempotencyService idempotency;

    public EventController(IdempotencyService idempotency) {
        this.idempotency = idempotency;
    }

    /** Send the same Idempotency-Key twice and the second call creates nothing new. */
    @PostMapping
    public ResponseEntity<EventResponse> create(@RequestHeader("Idempotency-Key") String key,
                                                @Valid @RequestBody EventRequest request) {
        if (key.isBlank() || key.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1 to 100 characters");
        }
        if (request.payload() == null || request.payload().isNull() || request.payload().isMissingNode()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "payload is required");
        }
        IngestResult result = idempotency.ingest(CurrentClient.id(), key.trim(), request.type(),
                request.payload().toString());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new EventResponse(result.eventId(), result.duplicate()));
    }
}
