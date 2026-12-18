package com.webhooks.core;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SignatureServiceTest {

    private final SignatureService signer = new SignatureService();

    @Test
    void matchesSignatureComputedWithOpenssl() {
        // echo -n '1700000000.{"a":1}' | openssl dgst -sha256 -hmac "secret"
        String expected = "49f24e537407743fa4a0242bb63b94b9a47ee99cbbe071ccd8a22550ae411686";
        assertThat(signer.sign("secret", 1700000000L, "{\"a\":1}")).isEqualTo(expected);
    }

    @Test
    void changingOneCharacterOfTheBodyChangesTheSignature() {
        String a = signer.sign("secret", 1700000000L, "{\"a\":1}");
        String b = signer.sign("secret", 1700000000L, "{\"a\":2}");
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void changingTheTimestampChangesTheSignature() {
        String a = signer.sign("secret", 1700000000L, "{}");
        String b = signer.sign("secret", 1700000001L, "{}");
        assertThat(a).isNotEqualTo(b);
    }
}
