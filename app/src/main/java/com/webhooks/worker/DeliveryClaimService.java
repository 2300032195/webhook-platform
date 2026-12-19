package com.webhooks.worker;

import com.webhooks.repo.DeliveryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Its own Spring bean so @Transactional really applies (a self-call inside the same class skips the proxy).
 * The transaction is short: lock rows, mark them IN_PROGRESS, commit. The HTTP call happens afterwards.
 */
@Service
public class DeliveryClaimService {
    private final DeliveryRepository deliveries;
    private final Clock clock;
    private final long lockSeconds;

    public DeliveryClaimService(DeliveryRepository deliveries, Clock clock,
                                @Value("${webhooks.worker.lock-seconds:60}") long lockSeconds) {
        this.deliveries = deliveries;
        this.clock = clock;
        this.lockSeconds = lockSeconds;
    }

    @Transactional
    public List<Long> claimBatch(int n) {
        Instant now = clock.instant();
        List<Long> ids = deliveries.lockDueIds(now, n);
        if (!ids.isEmpty()) {
            deliveries.markInProgress(ids, now.plusSeconds(lockSeconds));
        }
        return ids;
    }
}
