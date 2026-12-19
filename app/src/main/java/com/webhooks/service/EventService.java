package com.webhooks.service;

import com.webhooks.domain.EventRecord;
import com.webhooks.repo.DeliveryRepository;
import com.webhooks.repo.EndpointRepository;
import com.webhooks.repo.EventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
public class EventService {
    private final EventRepository events;
    private final EndpointRepository endpoints;
    private final DeliveryRepository deliveries;
    private final Clock clock;

    public EventService(EventRepository events, EndpointRepository endpoints,
                        DeliveryRepository deliveries, Clock clock) {
        this.events = events;
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.clock = clock;
    }

    /**
     * The event row and ALL its delivery rows are saved in one transaction:
     * either everything exists or nothing does. That is the "never silently lose an event" guarantee.
     */
    @Transactional
    public IngestResult ingest(long clientId, String key, String type, String payloadJson) {
        Optional<EventRecord> existing = events.findByClientAndKey(clientId, key);
        if (existing.isPresent()) {
            return new IngestResult(existing.get().id(), true);
        }
        long eventId = events.insert(clientId, type, payloadJson, key);
        Instant now = clock.instant();
        for (long endpointId : endpoints.findSubscribedEndpointIds(clientId, type)) {
            deliveries.insertPending(eventId, endpointId, now);
        }
        return new IngestResult(eventId, false);
    }
}
