package com.webhooks.worker;

import com.webhooks.core.BackoffCalculator;
import com.webhooks.core.SignatureService;
import com.webhooks.core.SsrfException;
import com.webhooks.core.SsrfGuard;
import com.webhooks.domain.DeliveryJob;
import com.webhooks.repository.DeliveryRepository;
import com.webhooks.repository.EndpointRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DeliveryProcessorTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final int MAX_ATTEMPTS = 8;

    @Mock DeliveryRepository deliveries;
    @Mock EndpointRepository endpoints;
    @Mock WebhookSender sender;
    @Mock SsrfGuard ssrf;

    private DeliveryProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new DeliveryProcessor(deliveries, endpoints, sender, new SignatureService(), ssrf,
                new BackoffCalculator(5, 3600, new Random(1)), Clock.fixed(NOW, ZoneOffset.UTC), MAX_ATTEMPTS, 20);
    }

    private DeliveryJob job(int attemptCount) {
        return new DeliveryJob(1L, 10L, 5L, attemptCount, "IN_PROGRESS",
                "https://example.com/hook", "secret", "order.paid", "{\"a\":1}");
    }

    @Test
    void http200MarksSucceededAndResetsEndpointFailures() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(0)));
        when(sender.send(anyString(), anyString(), anyMap())).thenReturn(new SendResult(200, 12, null));

        processor.process(1L);

        verify(deliveries).insertAttempt(1L, 1, 200, 12, null);
        verify(deliveries).markSucceeded(1L, 1);
        verify(endpoints).resetFailures(5L);
        verify(deliveries, never()).markRetrying(anyLong(), anyInt(), any());
    }

    @Test
    void http500MarksRetryingWithAFutureTime() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(0)));
        when(sender.send(anyString(), anyString(), anyMap())).thenReturn(new SendResult(500, 8, null));

        processor.process(1L);

        ArgumentCaptor<Instant> next = ArgumentCaptor.forClass(Instant.class);
        verify(deliveries).markRetrying(eq(1L), eq(1), next.capture());
        assertThat(next.getValue()).isAfter(NOW);
        verify(endpoints).recordFailure(5L, 20);
        verify(deliveries, never()).markDead(anyLong(), anyInt());
    }

    @Test
    void failureOnTheFinalAttemptMarksDead() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(MAX_ATTEMPTS - 1)));
        when(sender.send(anyString(), anyString(), anyMap())).thenReturn(new SendResult(500, 8, null));

        processor.process(1L);

        verify(deliveries).markDead(1L, MAX_ATTEMPTS);
        verify(deliveries, never()).markRetrying(anyLong(), anyInt(), any());
    }

    @Test
    void timeoutIsRecordedAsAnErrorAttemptAndRetried() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(2)));
        when(sender.send(anyString(), anyString(), anyMap())).thenReturn(new SendResult(null, 5000, "timeout: request timed out"));

        processor.process(1L);

        verify(deliveries).insertAttempt(1L, 3, null, 5000, "timeout: request timed out");
        verify(deliveries).markRetrying(eq(1L), eq(3), any(Instant.class));
    }

    @Test
    void blockedByTheSsrfGuardIsRecordedAndNeverSent() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(0)));
        doThrow(new SsrfException("Address not allowed: 127.0.0.1")).when(ssrf).validate(anyString());

        processor.process(1L);

        verify(sender, never()).send(anyString(), anyString(), anyMap());
        verify(deliveries).insertAttempt(eq(1L), eq(1), isNull(), anyInt(), eq("SSRF blocked: Address not allowed: 127.0.0.1"));
        verify(deliveries).markRetrying(eq(1L), eq(1), any(Instant.class));
    }

    @Test
    void rowsThatAreNotInProgressAreIgnored() {
        DeliveryJob j = new DeliveryJob(1L, 10L, 5L, 0, "SUCCEEDED", "https://example.com", "s", "t", "{}");
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(j));

        processor.process(1L);

        verify(sender, never()).send(anyString(), anyString(), anyMap());
    }

    @Test
    void sendsSignedHeadersMatchingTheBody() {
        when(deliveries.loadJob(1L)).thenReturn(Optional.of(job(0)));
        when(sender.send(anyString(), anyString(), anyMap())).thenReturn(new SendResult(200, 1, null));

        processor.process(1L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(sender).send(eq("https://example.com/hook"), eq("{\"a\":1}"), headers.capture());
        long ts = NOW.getEpochSecond();
        assertThat(headers.getValue())
                .containsEntry("X-Event-Id", "10")
                .containsEntry("X-Delivery-Id", "1")
                .containsEntry("X-Timestamp", String.valueOf(ts))
                .containsEntry("X-Signature", new SignatureService().sign("secret", ts, "{\"a\":1}"));
    }
}
