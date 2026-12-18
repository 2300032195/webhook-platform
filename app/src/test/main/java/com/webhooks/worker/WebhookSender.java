package com.webhooks.worker;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** Plain java.net.http client. Redirects are NEVER followed (SSRF protection). */
@Component
public class WebhookSender {
    private final HttpClient client;
    private final Duration requestTimeout;

    public WebhookSender(@Value("${webhooks.http.timeout-seconds:5}") int timeoutSeconds) {
        this.requestTimeout = Duration.ofSeconds(timeoutSeconds);
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(timeoutSeconds))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public SendResult send(String url, String body, Map<String, String> headers) {
        long start = System.nanoTime();
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                    .timeout(requestTimeout)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            headers.forEach(b::header);
            HttpResponse<Void> resp = client.send(b.build(), HttpResponse.BodyHandlers.discarding());
            return new SendResult(resp.statusCode(), elapsedMs(start), null);
        } catch (HttpTimeoutException e) {
            return new SendResult(null, elapsedMs(start), "timeout: " + e.getMessage());
        } catch (IOException e) {
            return new SendResult(null, elapsedMs(start), "io error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new SendResult(null, elapsedMs(start), "interrupted");
        } catch (RuntimeException e) {
            return new SendResult(null, elapsedMs(start), "error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static int elapsedMs(long startNanos) {
        return (int) ((System.nanoTime() - startNanos) / 1_000_000);
    }
}
