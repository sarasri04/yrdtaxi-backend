package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

/**
 * Delivers a verification code by SMS through MSG91 (Send OTP API v5).
 * The code itself is created and checked by {@link OtpService}; MSG91 only sends it.
 *
 * Needs MSG91_AUTH_KEY and MSG91_OTP_TEMPLATE_ID (a DLT-approved OTP template that
 * contains ##OTP##). Without them, the code is printed in the backend console via
 * {@link SmsService} — fine for local testing, never for production.
 */
@Service
public class OtpSmsSender {

    private static final Logger log = LoggerFactory.getLogger(OtpSmsSender.class);

    private final RestClient restClient;
    private final String authKey;
    private final String templateId;
    private final String baseUrl;

    @Autowired
    private SmsService consoleSms;

    @Autowired
    public OtpSmsSender(
            @Value("${msg91.auth-key:}") String authKey,
            @Value("${msg91.otp-template-id:}") String templateId,
            @Value("${msg91.base-url:https://control.msg91.com}") String baseUrl) {
        this(RestClient.builder().requestFactory(timeouts()), authKey, templateId, baseUrl);
    }

    /** For tests: a builder bound to a mock server. */
    OtpSmsSender(RestClient.Builder builder, String authKey, String templateId, String baseUrl) {

        this.restClient = builder.build();
        this.authKey = authKey == null ? "" : authKey.trim();
        this.templateId = templateId == null ? "" : templateId.trim();
        this.baseUrl = baseUrl;

        if (!isConfigured()) {
            log.warn("MSG91 is not configured (MSG91_AUTH_KEY / MSG91_OTP_TEMPLATE_ID): "
                    + "registration codes are only printed in this console, not sent by SMS.");
        }
    }

    public boolean isConfigured() {
        return !authKey.isEmpty() && !templateId.isEmpty();
    }

    /**
     * Sends {@code code} to the 10-digit Indian mobile {@code phone}.
     * Throws 502 with a readable message if MSG91 does not accept it.
     */
    public void send(String phone, String code) {
        if (!isConfigured()) {
            consoleSms.sendSms(phone,
                    "Your YRD TAXI verification code is " + code + ". It is valid for 5 minutes.");
            return;
        }

        Map<?, ?> response;
        try {
            response = restClient.post()
                    .uri(baseUrl + "/api/v5/otp?template_id={t}&mobile={m}&otp={o}",
                            templateId, "91" + phone, code)
                    .header("authkey", authKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of())
                    .retrieve()
                    .body(Map.class);
        } catch (RestClientException e) {
            // Never log the auth key or the code.
            log.error("MSG91 request failed for ******{}: {}", last4(phone), e.getMessage());
            throw smsFailed();
        }

        // MSG91 answers HTTP 200 for errors too: only "type":"success" means sent.
        Object type = response == null ? null : response.get("type");
        if (!"success".equals(type)) {
            log.error("MSG91 did not send the code to ******{}: {}", last4(phone),
                    response == null ? "empty response" : response.get("message"));
            throw smsFailed();
        }

        log.info("MSG91 sent a verification code to ******{} (request {})",
                last4(phone), response.get("request_id"));
    }

    // A slow MSG91 must not hold the registration request for long.
    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5_000);
        f.setReadTimeout(10_000);
        return f;
    }

    private static ApiException smsFailed() {
        return new ApiException(HttpStatus.BAD_GATEWAY,
                "We couldn't send the SMS right now. Please try again in a minute.");
    }

    private static String last4(String phone) {
        return phone == null || phone.length() < 4 ? "" : phone.substring(phone.length() - 4);
    }
}
