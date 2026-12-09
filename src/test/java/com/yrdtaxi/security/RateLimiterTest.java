package com.yrdtaxi.security;

import com.yrdtaxi.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {

    private static final RateLimiter.Limit THREE_PER_MINUTE =
            new RateLimiter.Limit("test", 3, Duration.ofMinutes(1));

    private RateLimiter limiter;
    private Instant now = Instant.parse("2026-12-09T10:00:00Z");

    @BeforeEach
    void setUp() {
        limiter = new RateLimiter();
        setClock();
    }

    private void setClock() {
        ReflectionTestUtils.setField(limiter, "clock", Clock.fixed(now, ZoneOffset.UTC));
    }

    private void advance(Duration d) {
        now = now.plus(d);
        setClock();
    }

    @Test
    void blocksAfterLimitWith429() {
        for (int i = 0; i < 3; i++) limiter.check(THREE_PER_MINUTE, "1.2.3.4");

        ApiException e = assertThrows(ApiException.class,
                () -> limiter.check(THREE_PER_MINUTE, "1.2.3.4"));
        assertEquals(429, e.getStatus().value());
        assertTrue(e.getMessage().startsWith("Too many requests. Please try again in"));
    }

    @Test
    void keysAreCountedSeparately() {
        for (int i = 0; i < 3; i++) limiter.check(THREE_PER_MINUTE, "1.2.3.4");
        assertDoesNotThrow(() -> limiter.check(THREE_PER_MINUTE, "5.6.7.8"));
    }

    @Test
    void windowSlides() {
        limiter.check(THREE_PER_MINUTE, "k");
        advance(Duration.ofSeconds(30));
        limiter.check(THREE_PER_MINUTE, "k");
        limiter.check(THREE_PER_MINUTE, "k");
        assertThrows(ApiException.class, () -> limiter.check(THREE_PER_MINUTE, "k"));

        // the first request leaves the window after 60 s: one slot frees up
        advance(Duration.ofSeconds(31));
        assertDoesNotThrow(() -> limiter.check(THREE_PER_MINUTE, "k"));
        assertThrows(ApiException.class, () -> limiter.check(THREE_PER_MINUTE, "k"));
    }

    @Test
    void blockedRequestsDoNotExtendTheBlock() {
        for (int i = 0; i < 3; i++) limiter.check(THREE_PER_MINUTE, "k");
        for (int i = 0; i < 10; i++) {
            assertThrows(ApiException.class, () -> limiter.check(THREE_PER_MINUTE, "k"));
        }
        advance(Duration.ofSeconds(61));
        assertDoesNotThrow(() -> limiter.check(THREE_PER_MINUTE, "k"));
    }

    @Test
    void clientKeyIsTheConnectionAddressNotAForwardedHeader() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr("10.0.0.7");
        req.addHeader("X-Forwarded-For", "1.1.1.1"); // can be faked by any client

        assertEquals("10.0.0.7", RateLimiter.clientKey(req));
        assertEquals("unknown", RateLimiter.clientKey(null));
    }
}
