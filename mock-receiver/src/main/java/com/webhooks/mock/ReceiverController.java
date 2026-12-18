package com.webhooks.mock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A fake customer server. It verifies the signature, then randomly fails or is slow.
 * "timeout mode": the event is RECORDED, then the response is delayed past the platform's 5s timeout.
 * The platform sees a timeout and retries; the receiver sees the same delivery twice. That is real
 * at-least-once behaviour and the only honest way to produce duplicates in a load test.
 */
@RestController
public class ReceiverController {

    private final double failureRate;
    private final long latencyMs;
    private final String secret;
    private final double timeoutModeRate;
    private final long timeoutSleepMs;
    private final long maxAgeSeconds;

    // key = X-Delivery-Id (one delivery = one event sent to one endpoint)
    private final ConcurrentHashMap<String, AtomicInteger> received = new ConcurrentHashMap<>();
    private final AtomicLong totalRecorded = new AtomicLong();
    private final AtomicLong injectedFailures = new AtomicLong();
    private final AtomicLong badSignatures = new AtomicLong();

    public ReceiverController(@Value("${receiver.failure-rate:0.4}") double failureRate,
                              @Value("${receiver.latency-ms:0}") long latencyMs,
                              @Value("${receiver.secret:dev-secret}") String secret,
                              @Value("${receiver.timeout-mode-rate:0.02}") double timeoutModeRate,
                              @Value("${receiver.timeout-sleep-ms:6000}") long timeoutSleepMs,
                              @Value("${receiver.max-age-seconds:300}") long maxAgeSeconds) {
        this.failureRate = failureRate;
        this.latencyMs = latencyMs;
        this.secret = secret;
        this.timeoutModeRate = timeoutModeRate;
        this.timeoutSleepMs = timeoutSleepMs;
        this.maxAgeSeconds = maxAgeSeconds;
    }

    @PostMapping("/hook")
    public ResponseEntity<String> hook(@RequestBody String body,
                                       @RequestHeader("X-Event-Id") String eventId,
                                       @RequestHeader("X-Delivery-Id") String deliveryId,
                                       @RequestHeader("X-Timestamp") long timestamp,
                                       @RequestHeader("X-Signature") String signature) throws InterruptedException {
        long age = Math.abs(System.currentTimeMillis() / 1000 - timestamp);
        if (age > maxAgeSeconds) {
            badSignatures.incrementAndGet();
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("timestamp too old");
        }
        String expected = hmac(secret, timestamp + "." + body);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8))) {
            badSignatures.incrementAndGet();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("bad signature");
        }

        if (latencyMs > 0) {
            Thread.sleep(latencyMs);
        }

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (rnd.nextDouble() < failureRate) {
            injectedFailures.incrementAndGet();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("injected failure");
        }

        received.computeIfAbsent(deliveryId, k -> new AtomicInteger()).incrementAndGet();
        totalRecorded.incrementAndGet();

        if (rnd.nextDouble() < timeoutModeRate) {
            Thread.sleep(timeoutSleepMs); // processed, but the response arrives too late
        }
        return ResponseEntity.ok("ok");
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        long unique = received.size();
        long total = totalRecorded.get();
        return Map.of(
                "totalReceived", total,
                "uniqueDeliveries", unique,
                "duplicates", total - unique,
                "injectedFailures", injectedFailures.get(),
                "rejectedBySignatureOrAge", badSignatures.get());
    }

    @PostMapping("/stats/reset")
    public Map<String, String> reset() {
        received.clear();
        totalRecorded.set(0);
        injectedFailures.set(0);
        badSignatures.set(0);
        return Map.of("status", "reset");
    }

    static String hmac(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
