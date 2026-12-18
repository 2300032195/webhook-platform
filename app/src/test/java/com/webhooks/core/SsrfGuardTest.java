package com.webhooks.core;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsrfGuardTest {

    private final SsrfGuard guard = new SsrfGuard(true);

    @Test
    void blocksLoopbackPrivateAndMetadataAddresses() {
        for (String url : new String[]{
                "http://127.0.0.1/hook", "http://localhost:3306", "http://10.0.0.5/x", "http://192.168.1.10/x",
                "http://172.16.0.1/x", "http://169.254.169.254/latest/meta-data", "http://[::1]/x", "http://0.0.0.0/x"}) {
            assertThatThrownBy(() -> guard.validate(url)).as(url).isInstanceOf(SsrfException.class);
        }
    }

    @Test
    void blocksNonHttpSchemes() {
        assertThatThrownBy(() -> guard.validate("ftp://93.184.216.34/x")).isInstanceOf(SsrfException.class);
        assertThatThrownBy(() -> guard.validate("file:///etc/passwd")).isInstanceOf(SsrfException.class);
    }

    @Test
    void allowsPublicAddress() {
        assertThatCode(() -> guard.validate("https://93.184.216.34/hook")).doesNotThrowAnyException();
    }

    @Test
    void whenDisabledOnlyTheSchemeIsChecked() {
        SsrfGuard dev = new SsrfGuard(false);
        assertThatCode(() -> dev.validate("http://localhost:9090/hook")).doesNotThrowAnyException();
        assertThatThrownBy(() -> dev.validate("ftp://localhost/x")).isInstanceOf(SsrfException.class);
    }
}
