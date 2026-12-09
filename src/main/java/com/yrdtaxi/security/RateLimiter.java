package com.yrdtaxi.security;

import com.yrdtaxi.exception.ApiException;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory sliding-window rate limits for public endpoints that could be abused
 * (mobile lookup: guessing numbers to read names; send-otp: SMS cost / spamming a phone).
 * Counters live in this backend process: they reset on restart and are not shared
 * between several backend instances.
 */
@Component
public class RateLimiter {

    /** A limit: at most {@code max} requests per {@code window} for one key. */
    public record Limit(String name, int max, Duration window) {
    }

    // Booking form: a customer types one or two numbers; more is guessing.
    public static final Limit LOOKUP_PER_IP_MINUTE = new Limit("lookup-ip-min", 10, Duration.ofMinutes(1));
    public static final Limit LOOKUP_PER_IP_HOUR = new Limit("lookup-ip-hour", 60, Duration.ofHours(1));

    // Registration codes (each one is an SMS). OtpService also enforces 30 s between sends.
    public static final Limit OTP_PER_IP_HOUR = new Limit("otp-ip-hour", 10, Duration.ofHours(1));
    public static final Limit OTP_PER_PHONE_HOUR = new Limit("otp-phone-hour", 5, Duration.ofHours(1));
    public static final Limit OTP_PER_PHONE_DAY = new Limit("otp-phone-day", 10, Duration.ofDays(1));

    // Add/change mobile on an account (send code + save, together): also caps
    // current-password guesses from a device that is left logged in.
    public static final Limit ACCOUNT_PHONE_PER_USER_HOUR = new Limit("account-phone-user-hour", 10, Duration.ofHours(1));

    private static final int CLEANUP_EVERY = 1000;

    private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    private Clock clock = Clock.systemUTC();

    /**
     * Counts one request for {@code key} under {@code limit}.
     * Throws 429 "Too many requests" when the limit is already used up.
     */
    public void check(Limit limit, String key) {
        Instant now = clock.instant();
        Instant windowStart = now.minus(limit.window());
        Deque<Instant> times = hits.computeIfAbsent(limit.name() + ":" + key, k -> new ArrayDeque<>());

        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().isAfter(windowStart)) {
                times.pollFirst();
            }

            if (times.size() >= limit.max()) {
                Duration wait = Duration.between(windowStart, times.peekFirst());
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many requests. Please try again in " + humanize(wait) + ".");
            }

            times.addLast(now);
        }

        if (calls.incrementAndGet() % CLEANUP_EVERY == 0) {
            cleanup(now);
        }
    }

    /**
     * The caller's address. Uses the direct connection address, not X-Forwarded-For,
     * which any client can fake. If the backend is put behind a proxy / load balancer,
     * configure Spring's forwarded-header handling (server.forward-headers-strategy)
     * so that getRemoteAddr() returns the real client.
     */
    public static String clientKey(HttpServletRequest request) {
        String addr = request == null ? null : request.getRemoteAddr();
        return addr == null || addr.isBlank() ? "unknown" : addr;
    }

    // Drop keys whose newest hit is older than the longest window (1 day).
    private void cleanup(Instant now) {
        Instant oldest = now.minus(Duration.ofDays(1));
        hits.entrySet().removeIf(e -> {
            Deque<Instant> times = e.getValue();
            synchronized (times) {
                return times.isEmpty() || !times.peekLast().isAfter(oldest);
            }
        });
    }

    private static String humanize(Duration d) {
        long seconds = Math.max(1, d.getSeconds());
        if (seconds < 60) return seconds + " seconds";
        long minutes = (seconds + 59) / 60;
        if (minutes < 60) return minutes + (minutes == 1 ? " minute" : " minutes");
        long hours = (minutes + 59) / 60;
        return hours + (hours == 1 ? " hour" : " hours");
    }
}
