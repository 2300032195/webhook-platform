package com.webhooks.worker;

import com.webhooks.core.BackoffCalculator;
import com.webhooks.core.SignatureService;
import com.webhooks.core.SsrfException;
import com.webhooks.core.SsrfGuard;
import com.webhooks.domain.DeliveryJob;
import com.webhooks.repo.DeliveryRepository;
import com.webhooks.repo.EndpointRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** One delivery attempt. Runs on a worker thread and holds NO database transaction. */
@Component
public class DeliveryProcessor {
    private static final Logger log = LoggerFactory.getLogger(DeliveryProcessor.class);

    private final DeliveryRepository deliveries;
    private final EndpointRepository endpoints;
    private final WebhookSender sender;
    private final SignatureService signer;
    private final SsrfGuard ssrf;
    private final BackoffCalculator backoff;
    private final Clock clock;
    private final int maxAttempts;
    private final int pauseThreshold;

    public DeliveryProcessor(DeliveryRepository deliveries, EndpointRepository endpoints, WebhookSender sender,
                             SignatureService signer, SsrfGuard ssrf, BackoffCalculator backoff, Clock clock,
                             @Value("${webhooks.retry.max-attempts:8}") int maxAttempts,
                             @Value("${webhooks.endpoint.pause-threshold:20}") int pauseThreshold) {
        this.deliveries = deliveries;
        this.endpoints = endpoints;
        this.sender = sender;
        this.signer = signer;
        this.ssrf = ssrf;
        this.backoff = backoff;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.pauseThreshold = pauseThreshold;
    }

    public void process(long deliveryId) {
        Optional<DeliveryJob> opt = deliveries.loadJob(deliveryId);
        if (opt.isEmpty()) {
            return;
        }
        DeliveryJob job = opt.get();
        if (!"IN_PROGRESS".equals(job.status())) {
            return; // someone else already handled it
        }
        int attemptNo = job.attemptCount() + 1;
        SendResult result = attempt(job);
        deliveries.insertAttempt(job.id(), attemptNo, result.statusCode(), result.latencyMs(), result.error());

        if (result.success()) {
            deliveries.markSucceeded(job.id(), attemptNo);
            endpoints.resetFailures(job.endpointId());
            return;
        }

        endpoints.recordFailure(job.endpointId(), pauseThreshold);
        if (attemptNo >= maxAttempts) {
            deliveries.markDead(job.id(), attemptNo);
            log.warn("delivery {} is DEAD after {} attempts", job.id(), attemptNo);
        } else {
            Instant next = clock.instant().plus(backoff.delay(attemptNo - 1));
            deliveries.markRetrying(job.id(), attemptNo, next);
        }
    }

    private SendResult attempt(DeliveryJob job) {
        try {
            ssrf.validate(job.url()); // checked again right before sending
        } catch (SsrfException e) {
            return SendResult.failure("SSRF blocked: " + e.getMessage());
        }
        long timestamp = clock.instant().getEpochSecond();
        String signature = signer.sign(job.secret(), timestamp, job.payload());
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("X-Event-Id", String.valueOf(job.eventId()));
        headers.put("X-Delivery-Id", String.valueOf(job.id()));
        headers.put("X-Event-Type", job.eventType());
        headers.put("X-Timestamp", String.valueOf(timestamp));
        headers.put("X-Signature", signature);
        return sender.send(job.url(), job.payload(), headers);
    }
}
