package com.webhooks.web;

import com.webhooks.domain.AttemptRecord;
import com.webhooks.domain.DeliveryStatus;
import com.webhooks.domain.DeliverySummary;
import com.webhooks.repo.DeliveryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.List;
import java.util.Map;

/** Admin only (JWT). */
@RestController
@RequestMapping("/deliveries")
public class DeliveryController {

    public record DeliveryDetail(DeliverySummary delivery, List<AttemptRecord> attempts) {}

    private final DeliveryRepository deliveries;
    private final Clock clock;

    public DeliveryController(DeliveryRepository deliveries, Clock clock) {
        this.deliveries = deliveries;
        this.clock = clock;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        String s = null;
        if (status != null && !status.isBlank()) {
            try {
                s = DeliveryStatus.valueOf(status.trim().toUpperCase()).name();
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown status: " + status);
            }
        }
        int p = Math.max(page, 0);
        int sz = Math.min(Math.max(size, 1), 200);
        return Map.of("page", p, "size", sz, "total", deliveries.count(s), "items", deliveries.list(s, p, sz));
    }

    @GetMapping("/{id}")
    public DeliveryDetail get(@PathVariable long id) {
        DeliverySummary d = deliveries.findSummary(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "delivery not found"));
        return new DeliveryDetail(d, deliveries.attempts(id));
    }

    /** Only DEAD deliveries can be replayed. */
    @PostMapping("/{id}/replay")
    public ResponseEntity<Void> replay(@PathVariable long id) {
        DeliverySummary d = deliveries.findSummary(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "delivery not found"));
        if (!DeliveryStatus.DEAD.name().equals(d.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "only DEAD deliveries can be replayed");
        }
        deliveries.replay(id, clock.instant());
        return ResponseEntity.accepted().build();
    }
}
