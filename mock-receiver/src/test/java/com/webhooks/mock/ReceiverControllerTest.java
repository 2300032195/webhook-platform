package com.webhooks.mock;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ReceiverControllerTest {

    private static final String BODY = "{\"a\":1}";

    private ReceiverController receiver(double failureRate) {
        return new ReceiverController(failureRate, 0, "secret", 0, 0, 300);
    }

    @Test
    void acceptsValidSignatureAndCountsDuplicates() throws Exception {
        ReceiverController r = receiver(0);
        long ts = System.currentTimeMillis() / 1000;
        String sig = ReceiverController.hmac("secret", ts + "." + BODY);

        assertThat(r.hook(BODY, "1", "7", ts, sig).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(r.hook(BODY, "1", "7", ts, sig).getStatusCode()).isEqualTo(HttpStatus.OK); // same delivery again

        assertThat(r.stats()).containsEntry("totalReceived", 2L)
                .containsEntry("uniqueDeliveries", 1L)
                .containsEntry("duplicates", 1L);
    }

    @Test
    void rejectsBadSignature() throws Exception {
        long ts = System.currentTimeMillis() / 1000;
        assertThat(receiver(0).hook(BODY, "1", "7", ts, "deadbeef").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsOldTimestamp() throws Exception {
        long ts = System.currentTimeMillis() / 1000 - 3600;
        String sig = ReceiverController.hmac("secret", ts + "." + BODY);
        assertThat(receiver(0).hook(BODY, "1", "7", ts, sig).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void failureRateOneAlwaysReturns500() throws Exception {
        long ts = System.currentTimeMillis() / 1000;
        String sig = ReceiverController.hmac("secret", ts + "." + BODY);
        assertThat(receiver(1.0).hook(BODY, "1", "7", ts, sig).getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
