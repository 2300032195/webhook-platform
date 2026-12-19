package com.webhooks.service;

import com.webhooks.repo.EventRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Wrapper that lives OUTSIDE the transactional method. If two identical requests race, both pass the
 * "already exists?" check, and the database unique key rejects the second insert. That transaction is
 * already rolled back, so we catch here, then re-read the winner's event in a fresh query.
 */
@Service
public class IdempotencyService {
    private final EventService eventService;
    private final EventRepository events;

    public IdempotencyService(EventService eventService, EventRepository events) {
        this.eventService = eventService;
        this.events = events;
    }

    public IngestResult ingest(long clientId, String key, String type, String payloadJson) {
        try {
            return eventService.ingest(clientId, key, type, payloadJson);
        } catch (DuplicateKeyException e) {
            long id = events.findByClientAndKey(clientId, key)
                    .orElseThrow(() -> e)
                    .id();
            return new IngestResult(id, true);
        }
    }
}
