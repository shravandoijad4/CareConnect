package com.careconnect.patient_service.provisioning;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.careconnect.patient_service.exception.TooManyRequestsException;

class RegistrationRateLimiterTest {

    private static final String CALLER = "203.0.113.7";

    @Test
    void allowsUpToTheLimitAndRefusesTheNext() {
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(3, 100, Duration.ofHours(1));

        for (int i = 0; i < 3; i++) {
            limiter.check(CALLER);
        }

        assertThatThrownBy(() -> limiter.check(CALLER))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("Too many clinic registrations");
    }

    @Test
    void countsEachCallerSeparately() {
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(2, 100, Duration.ofHours(1));

        limiter.check(CALLER);
        limiter.check(CALLER);

        assertThatCode(() -> limiter.check("203.0.113.8")).doesNotThrowAnyException();
    }

    @Test
    void forgetsHitsOnceTheWindowHasPassed() throws Exception {
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(1, 100, Duration.ofMillis(40));

        limiter.check(CALLER);
        assertThatThrownBy(() -> limiter.check(CALLER)).isInstanceOf(TooManyRequestsException.class);

        Thread.sleep(60);

        assertThatCode(() -> limiter.check(CALLER)).doesNotThrowAnyException();
    }

    @Test
    void theTotalWindowCatchesACallerThatKeepsChangingAddress() {
        RegistrationRateLimiter limiter = new RegistrationRateLimiter(5, 3, Duration.ofHours(1));

        for (int i = 0; i < 3; i++) {
            limiter.check("203.0.113." + i);
        }

        assertThatThrownBy(() -> limiter.check("203.0.113.99"))
                .isInstanceOf(TooManyRequestsException.class);
    }
}
