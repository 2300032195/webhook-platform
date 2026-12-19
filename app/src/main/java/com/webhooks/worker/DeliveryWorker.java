package com.webhooks.worker;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Polls for due deliveries, claims them in a short transaction, then sends them on a fixed thread pool.
 * A semaphore limits how many deliveries are claimed-but-unfinished, so we never claim more than the pool
 * can handle before the 60s lock expires.
 */
@Component
public class DeliveryWorker {
    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);

    private final DeliveryClaimService claimService;
    private final DeliveryProcessor processor;
    private final int threads;
    private final int batchSize;
    private ExecutorService pool;
    private Semaphore inflight;

    public DeliveryWorker(DeliveryClaimService claimService, DeliveryProcessor processor,
                          @Value("${webhooks.worker.threads:16}") int threads,
                          @Value("${webhooks.worker.batch-size:50}") int batchSize) {
        this.claimService = claimService;
        this.processor = processor;
        this.threads = threads;
        this.batchSize = batchSize;
    }

    @PostConstruct
    void init() {
        pool = Executors.newFixedThreadPool(threads);
        inflight = new Semaphore(threads * 4);
    }

    @PreDestroy
    void shutdown() {
        pool.shutdown();
        try {
            pool.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Scheduled(fixedDelayString = "${webhooks.worker.poll-ms:200}")
    public void tick() {
        try {
            while (true) {
                int want = Math.min(batchSize, inflight.availablePermits());
                if (want <= 0) {
                    return;
                }
                List<Long> ids = claimService.claimBatch(want);
                for (Long id : ids) {
                    inflight.acquireUninterruptibly(); // only this scheduler thread acquires, so it never blocks
                    pool.submit(() -> run(id));
                }
                if (ids.size() < want) {
                    return;
                }
            }
        } catch (Exception e) {
            log.error("worker tick failed", e);
        }
    }

    private void run(long id) {
        try {
            processor.process(id);
        } catch (Exception e) {
            // the row stays IN_PROGRESS and the reaper hands it back after the lock expires
            log.error("processing delivery {} failed", id, e);
        } finally {
            inflight.release();
        }
    }
}
