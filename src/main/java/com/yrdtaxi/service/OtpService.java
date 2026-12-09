package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One-time codes that prove a person owns a mobile number (used at registration).
 * Codes live in memory: 6 digits, valid 5 minutes, 5 wrong tries, 30 s between sends.
 * Sending goes through {@link OtpSmsSender} (MSG91; console only when MSG91 isn't configured).
 */
@Service
public class OtpService {

    static final int VALID_SECONDS = 300;
    static final int RESEND_AFTER_SECONDS = 30;
    static final int MAX_ATTEMPTS = 5;

    private record Pending(String code, Instant expiresAt, Instant sentAt, int attempts) {
    }

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    @Autowired
    private OtpSmsSender smsSender;

    private Clock clock = Clock.systemUTC();

    /** Sends a new code to the (normalized) phone. */
    public void send(String phone) {
        Instant now = clock.instant();
        Pending old = pending.get(phone);

        if (old != null && old.sentAt().plusSeconds(RESEND_AFTER_SECONDS).isAfter(now)) {
            throw ApiException.conflict("Please wait 30 seconds before asking for a new code.");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        pending.put(phone, new Pending(code, now.plusSeconds(VALID_SECONDS), now, 0));

        try {
            smsSender.send(phone, code);
        } catch (RuntimeException e) {
            // Not delivered: forget it, so the customer can try again straight away.
            pending.remove(phone);
            throw e;
        }
    }

    /** Checks the code; on success it is used up. Throws 400 with a readable message otherwise. */
    public void verify(String phone, String code) {
        Pending p = pending.get(phone);

        if (p == null || p.expiresAt().isBefore(clock.instant())) {
            pending.remove(phone);
            throw ApiException.badRequest("The code has expired. Please ask for a new code.");
        }

        if (code == null || !p.code().equals(code.trim())) {
            int attempts = p.attempts() + 1;
            if (attempts >= MAX_ATTEMPTS) {
                pending.remove(phone);
                throw ApiException.badRequest("Too many wrong codes. Please ask for a new code.");
            }
            pending.put(phone, new Pending(p.code(), p.expiresAt(), p.sentAt(), attempts));
            throw ApiException.badRequest("Wrong verification code.");
        }

        pending.remove(phone);
    }
}
