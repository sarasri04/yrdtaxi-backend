package com.yrdtaxi.security;

import com.yrdtaxi.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class JwtAuthInterceptorTest {

    private final JwtService jwtService = new JwtService("", 60_000);
    private final JwtAuthInterceptor interceptor = new JwtAuthInterceptor(jwtService);

    private String tokenFor(String role) {
        User u = new User();
        u.setId(7L);
        u.setEmail(role.toLowerCase() + "@example.com");
        u.setName("Test " + role);
        u.setRole(role);
        return jwtService.generateToken(u);
    }

    /** Returns the HTTP status: 200 when the request is allowed through. */
    private int call(String method, String path, String token) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, path);
        if (token != null) {
            req.addHeader("Authorization", "Bearer " + token);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        boolean allowed = interceptor.preHandle(req, res, new Object());
        return allowed ? 200 : res.getStatus();
    }

    @Test
    void publicEndpointsNeedNoToken() throws Exception {
        assertEquals(200, call("POST", "/api/auth/login", null));
        assertEquals(200, call("POST", "/api/auth/register", null));
        assertEquals(200, call("POST", "/api/bookings", null));
        assertEquals(200, call("POST", "/api/payments/create-order", null));
        assertEquals(200, call("GET", "/api/bank-details", null));
        assertEquals(200, call("GET", "/api/coupons/apply", null));
    }

    @Test
    void invoicePdfNeedsCustomerOrAdminLogin() throws Exception {
        assertEquals(401, call("GET", "/api/bookings/5/invoice/pdf", null));
        assertEquals(200, call("GET", "/api/bookings/5/invoice/pdf", tokenFor("CUSTOMER")));
        assertEquals(200, call("GET", "/api/bookings/5/invoice/pdf", tokenFor("ADMIN")));
        assertEquals(403, call("GET", "/api/bookings/5/invoice/pdf", tokenFor("DRIVER")));
    }

    @Test
    void adminBusinessEndpointsAreAdminOnly() throws Exception {
        for (String[] req : new String[][] {
                {"GET", "/api/admin/summary"},
                {"GET", "/api/admin/fleet"},
                {"GET", "/api/admin/customers"},
                {"POST", "/api/vehicles"},
                {"PUT", "/api/vehicles/3"},
                {"POST", "/api/drivers"},
                {"PUT", "/api/drivers/3"},
                {"DELETE", "/api/drivers/3"},
                {"GET", "/api/payments"},
                {"PUT", "/api/bookings/5/assign"},
                {"PUT", "/api/bookings/5/confirmation-sent"},
        }) {
            assertEquals(200, call(req[0], req[1], tokenFor("ADMIN")), req[1]);
            assertEquals(403, call(req[0], req[1], tokenFor("CUSTOMER")), req[1]);
            assertEquals(403, call(req[0], req[1], tokenFor("DRIVER")), req[1]);
        }
    }

    @Test
    void publicEndpointIgnoresBadToken() throws Exception {
        assertEquals(200, call("POST", "/api/bookings", "garbage"));
    }

    @Test
    void corsPreflightIsAllowed() throws Exception {
        assertEquals(200, call("OPTIONS", "/api/analytics/dashboard", null));
    }

    @Test
    void adminEndpointsRequireAdmin() throws Exception {
        assertEquals(401, call("GET", "/api/bookings", null));
        assertEquals(401, call("GET", "/api/bookings", "garbage"));
        assertEquals(403, call("GET", "/api/bookings", tokenFor("CUSTOMER")));
        assertEquals(403, call("GET", "/api/analytics/dashboard", tokenFor("DRIVER")));
        assertEquals(200, call("GET", "/api/bookings", tokenFor("ADMIN")));
        assertEquals(200, call("DELETE", "/api/coupons/3", tokenFor("ADMIN")));
    }

    @Test
    void unlistedEndpointsDefaultToAdmin() throws Exception {
        assertEquals(403, call("GET", "/api/vehicles", tokenFor("CUSTOMER")));
        assertEquals(403, call("POST", "/api/coupons", tokenFor("DRIVER")));
        assertEquals(403, call("GET", "/api/some/new/endpoint", tokenFor("CUSTOMER")));
    }

    @Test
    void customerEndpoints() throws Exception {
        assertEquals(401, call("GET", "/api/bookings/customer/phone/999", null));
        assertEquals(200, call("GET", "/api/bookings/customer/phone/999", tokenFor("CUSTOMER")));
        assertEquals(200, call("PUT", "/api/bookings/4/cancel", tokenFor("CUSTOMER")));
        assertEquals(200, call("POST", "/api/ratings", tokenFor("CUSTOMER")));
        assertEquals(403, call("POST", "/api/ratings", tokenFor("DRIVER")));
    }

    @Test
    void driverEndpoints() throws Exception {
        assertEquals(401, call("GET", "/api/drivers/2/bookings", null));
        assertEquals(403, call("GET", "/api/drivers/2/bookings", tokenFor("CUSTOMER")));
        assertEquals(200, call("GET", "/api/drivers/2/bookings", tokenFor("DRIVER")));
        assertEquals(200, call("PUT", "/api/bookings/4/verify-otp", tokenFor("DRIVER")));
        assertEquals(403, call("PUT", "/api/bookings/4/complete", tokenFor("CUSTOMER")));
        assertEquals(200, call("PUT", "/api/bookings/4/complete", tokenFor("ADMIN")));
    }

    @Test
    void tokenFromAnotherKeyIsRejected() throws Exception {
        JwtService otherServer = new JwtService("", 60_000);
        User u = new User();
        u.setId(1L);
        u.setEmail("a@example.com");
        u.setRole("ADMIN");
        assertEquals(401, call("GET", "/api/bookings", otherServer.generateToken(u)));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        JwtService shortLived = new JwtService("", -1_000);
        JwtAuthInterceptor strict = new JwtAuthInterceptor(shortLived);
        User u = new User();
        u.setId(1L);
        u.setEmail("a@example.com");
        u.setRole("ADMIN");

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/bookings");
        req.addHeader("Authorization", "Bearer " + shortLived.generateToken(u));
        MockHttpServletResponse res = new MockHttpServletResponse();

        assertFalse(strict.preHandle(req, res, new Object()));
        assertEquals(401, res.getStatus());
    }

    @Test
    void configuredSecretIsUsedAcrossInstances() {
        String secret = "a-test-secret-that-is-at-least-32-bytes-long";
        User u = new User();
        u.setId(1L);
        u.setEmail("a@example.com");
        u.setRole("ADMIN");

        String token = new JwtService(secret, 60_000).generateToken(u);
        assertNotNull(new JwtService(secret, 60_000).parse(token));
    }
}
