package com.webhooks.worker;

import com.webhooks.repo.DeliveryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Crash recovery. If the app dies while deliveries are IN_PROGRESS, their lock expires and they return to
 * the queue. A delivery whose HTTP call succeeded just before the crash is sent again: at-least-once.
 */
@Component
public class StaleLockReaper {
    private static final Logger log = LoggerFactory.getLogger(StaleLockReaper.class);

    private final DeliveryRepository deliveries;
    private final Clock clock;

    public StaleLockReaper(DeliveryRepository deliveries, Clock clock) {
        this.deliveries = deliveries;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${webhooks.worker.reaper-interval-ms:30000}")
    public void reap() {
        try {
            int n = deliveries.reapStale(clock.instant());
            if (n > 0) {
                log.warn("reaper returned {} stale deliveries to the queue", n);
            }
        } catch (Exception e) {
            log.error("reaper failed", e);
        }
    }
}
