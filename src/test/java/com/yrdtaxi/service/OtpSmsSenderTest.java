package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** The MSG91 call, against a mock HTTP server (no real SMS). */
class OtpSmsSenderTest {

    private static final String URL =
            "https://msg91.test/api/v5/otp?template_id=TPL1&mobile=919876543210&otp=123456";

    private MockRestServiceServer server;
    private OtpSmsSender sender;
    private SmsService console;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        sender = new OtpSmsSender(builder, "KEY1", "TPL1", "https://msg91.test");
        console = mock(SmsService.class);
        ReflectionTestUtils.setField(sender, "consoleSms", console);
    }

    @Test
    void sendsOtpWithAuthKeyHeaderAndCountryCode() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("authkey", "KEY1"))
                .andRespond(withSuccess("{\"type\":\"success\",\"request_id\":\"abc\"}",
                        MediaType.APPLICATION_JSON));

        sender.send("9876543210", "123456");

        server.verify();
        verifyNoInteractions(console); // the code is not printed when MSG91 is used
    }

    @Test
    void errorInA200ResponseIsAFailure() {
        server.expect(requestTo(URL))
                .andRespond(withSuccess("{\"type\":\"error\",\"message\":\"Invalid template\"}",
                        MediaType.APPLICATION_JSON));

        ApiException e = assertThrows(ApiException.class, () -> sender.send("9876543210", "123456"));
        assertEquals(502, e.getStatus().value());
        assertFalse(e.getMessage().contains("template")); // no provider details for the customer
    }

    @Test
    void httpErrorIsAFailure() {
        server.expect(requestTo(URL)).andRespond(withServerError());

        assertEquals(502, assertThrows(ApiException.class,
                () -> sender.send("9876543210", "123456")).getStatus().value());
    }

    @Test
    void withoutKeysTheCodeGoesToTheConsole() {
        OtpSmsSender notConfigured = new OtpSmsSender(RestClient.builder(), "", "", "https://msg91.test");
        ReflectionTestUtils.setField(notConfigured, "consoleSms", console);

        assertFalse(notConfigured.isConfigured());
        notConfigured.send("9876543210", "123456");

        verify(console).sendSms(eq("9876543210"), contains("123456"));
    }

    private static String contains(String s) {
        return org.mockito.ArgumentMatchers.contains(s);
    }

    private static String eq(String s) {
        return org.mockito.ArgumentMatchers.eq(s);
    }
}
