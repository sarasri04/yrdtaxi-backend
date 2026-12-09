package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OtpServiceTest {

    private OtpService otp;
    private OtpSmsSender sms;
    private Instant now = Instant.parse("2026-12-09T10:00:00Z");

    @BeforeEach
    void setUp() {
        otp = new OtpService();
        sms = mock(OtpSmsSender.class);
        ReflectionTestUtils.setField(otp, "smsSender", sms);
        setClock();
    }

    private void setClock() {
        ReflectionTestUtils.setField(otp, "clock", Clock.fixed(now, ZoneOffset.UTC));
    }

    private void advance(Duration d) {
        now = now.plus(d);
        setClock();
    }

    private String sentCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(sms, atLeastOnce()).send(eq("9876543210"), code.capture());
        return code.getValue();
    }

    @Test
    void failedSmsCanBeRetriedAtOnceAndLeavesNoValidCode() {
        doThrow(new ApiException(org.springframework.http.HttpStatus.BAD_GATEWAY, "no sms"))
                .doNothing()
                .when(sms).send(eq("9876543210"), anyString());

        assertThrows(ApiException.class, () -> otp.send("9876543210"));
        // the undelivered code is gone; a new send is allowed without the 30 s wait
        assertDoesNotThrow(() -> otp.send("9876543210"));
        assertTrue(sentCode().matches("\\d{6}"));
    }

    @Test
    void rightCodeWorksOnce() {
        otp.send("9876543210");
        String code = sentCode();

        otp.verify("9876543210", code);
        assertThrows(ApiException.class, () -> otp.verify("9876543210", code));
    }

    @Test
    void wrongCodeAndTooManyTries() {
        otp.send("9876543210");
        String code = sentCode();

        for (int i = 0; i < OtpService.MAX_ATTEMPTS - 1; i++) {
            assertThrows(ApiException.class, () -> otp.verify("9876543210", "000000x"));
        }
        assertThrows(ApiException.class, () -> otp.verify("9876543210", "000000x"));
        // locked out: even the right code no longer works
        assertThrows(ApiException.class, () -> otp.verify("9876543210", code));
    }

    @Test
    void codeExpires() {
        otp.send("9876543210");
        String code = sentCode();
        advance(Duration.ofSeconds(OtpService.VALID_SECONDS + 1));

        assertThrows(ApiException.class, () -> otp.verify("9876543210", code));
    }

    @Test
    void resendNeedsToWait() {
        otp.send("9876543210");
        assertThrows(ApiException.class, () -> otp.send("9876543210"));

        advance(Duration.ofSeconds(OtpService.RESEND_AFTER_SECONDS + 1));
        otp.send("9876543210");
        verify(sms, times(2)).send(eq("9876543210"), anyString());
    }

    private static String anyString() {
        return org.mockito.ArgumentMatchers.anyString();
    }
}
