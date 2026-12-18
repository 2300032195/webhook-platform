import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Plain Java load generator. No Maven needed. Run it with:
 *   java LoadGenerator.java <apiKey> [baseUrl] [events] [threads] [eventType]
 * Example:
 *   java LoadGenerator.java dev-api-key-change-me http://localhost:8080 10000 32 order.paid
 */
public class LoadGenerator {
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.out.println("usage: java LoadGenerator.java <apiKey> [baseUrl] [events] [threads] [eventType]");
            return;
        }
        String apiKey = args[0];
        String baseUrl = args.length > 1 ? args[1] : "http://localhost:8080";
        int events = args.length > 2 ? Integer.parseInt(args[2]) : 10_000;
        int threads = args.length > 3 ? Integer.parseInt(args[3]) : 32;
        String type = args.length > 4 ? args[4] : "order.paid";

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger failed = new AtomicInteger();
        AtomicInteger rateLimited = new AtomicInteger();
        AtomicLong totalLatencyMs = new AtomicLong();

        long start = System.nanoTime();
        for (int i = 0; i < events; i++) {
            final int n = i;
            pool.submit(() -> {
                String key = UUID.randomUUID().toString();
                String body = "{\"type\":\"" + type + "\",\"payload\":{\"orderId\":" + n + ",\"amount\":" + (n % 500) + "}}";
                HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/events"))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", "application/json")
                        .header("X-Api-Key", apiKey)
                        .header("Idempotency-Key", key)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                for (int attempt = 0; attempt < 20; attempt++) {
                    long t0 = System.nanoTime();
                    try {
                        HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
                        totalLatencyMs.addAndGet((System.nanoTime() - t0) / 1_000_000);
                        if (resp.statusCode() == 202) {
                            accepted.incrementAndGet();
                            return;
                        }
                        if (resp.statusCode() == 429) {
                            rateLimited.incrementAndGet();
                            Thread.sleep(100); // back off, then retry with the SAME idempotency key
                            continue;
                        }
                        failed.incrementAndGet();
                        return;
                    } catch (Exception e) {
                        failed.incrementAndGet();
                        return;
                    }
                }
                failed.incrementAndGet();
            });
        }
        pool.shutdown();
        pool.awaitTermination(1, TimeUnit.HOURS);
        double seconds = (System.nanoTime() - start) / 1e9;

        System.out.printf("events requested : %d%n", events);
        System.out.printf("accepted (202)   : %d%n", accepted.get());
        System.out.printf("failed           : %d%n", failed.get());
        System.out.printf("429 retries      : %d%n", rateLimited.get());
        System.out.printf("ingestion time   : %.1f s%n", seconds);
        System.out.printf("throughput       : %.0f events/s%n", accepted.get() / seconds);
        System.out.printf("avg latency      : %.1f ms%n", accepted.get() == 0 ? 0 : (double) totalLatencyMs.get() / accepted.get());
    }
}
