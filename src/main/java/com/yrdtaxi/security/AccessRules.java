
package com.yrdtaxi.security;

import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.List;
import java.util.Set;

public final class AccessRules {

    // Empty set means public access
    public static final Set<String> PUBLIC = Set.of();

    private static final Set<String> CUSTOMER =
            Set.of("CUSTOMER", "ADMIN");

    private static final Set<String> DRIVER =
            Set.of("DRIVER", "ADMIN");

    public static final Set<String> ADMIN =
            Set.of("ADMIN");

    private record Rule(
            String method,
            PathPattern pattern,
            Set<String> roles) {

        boolean matches(String requestMethod, PathContainer path) {
            return (method == null ||
                    method.equalsIgnoreCase(requestMethod))
                    && pattern.matches(path);
        }
    }

    private static Rule rule(
            String method,
            String pattern,
            Set<String> roles) {

        return new Rule(
                method,
                PathPatternParser.defaultInstance.parse(pattern),
                roles
        );
    }

    private static final List<Rule> RULES = List.of(

            // PUBLIC APIs
            rule(null, "/api/auth/**", PUBLIC),
            rule("GET", "/api/bookings/test", PUBLIC),

            // Guest booking (if guest booking is enabled)
            rule("POST", "/api/bookings", PUBLIC),

            // Public bank details
            rule("GET", "/api/bank-details", PUBLIC),
            rule("GET", "/api/bank-details/{id}", PUBLIC),

            // Payment endpoints
            rule("POST", "/api/payments/create-order", PUBLIC),
            rule("POST", "/api/payments/verify", PUBLIC),
            rule("POST", "/api/payments/bank-transfer", PUBLIC),
            rule("POST", "/api/payments/webhook/**", PUBLIC),

            // Public information
            rule("GET", "/api/coupons/apply", PUBLIC),
            rule("GET", "/api/routes", PUBLIC),
            rule("GET", "/api/routes/search", PUBLIC),
            rule("GET", "/api/ratings/driver/**", PUBLIC),
            rule("GET", "/api/drivers/location", PUBLIC),
            rule("GET", "/api/drivers/{id}/location", PUBLIC),
            rule("GET", "/api/drivers/{id}/rating", PUBLIC),
            // booking-form autofill by mobile: name + masked email only
            rule("GET", "/api/customers/lookup", PUBLIC),

            // CUSTOMER AND ADMIN
            // (must stay above the ADMIN-only GET /api/bookings/{id})
            rule("GET", "/api/bookings/mine", CUSTOMER),
            // add a mobile to the caller's own account (AccountController)
            rule(null, "/api/account/**", CUSTOMER),
            rule("GET", "/api/bookings/customer/**", CUSTOMER),
            rule("GET", "/api/bookings/{id}/invoice", CUSTOMER),
            // controller checks a customer only gets their own invoice (by email)
            rule("GET", "/api/bookings/{id}/invoice/pdf", CUSTOMER),
            rule("PUT", "/api/bookings/{id}/cancel", CUSTOMER),
            rule("POST", "/api/ratings", CUSTOMER),

            // DRIVER AND ADMIN
            // (controllers also check a DRIVER only touches their own record/trips)
            rule("GET", "/api/drivers/me", DRIVER),
            rule("GET", "/api/drivers/{id}/bookings", DRIVER),
            rule("GET", "/api/drivers/{id}/completed-trips", DRIVER),
            rule("GET", "/api/drivers/{id}/earnings", DRIVER),

            rule("PUT", "/api/drivers/{id}/online", DRIVER),
            rule("PUT", "/api/drivers/{id}/offline", DRIVER),
            rule("PUT", "/api/drivers/{id}/availability", DRIVER),

            rule("POST", "/api/drivers/location", DRIVER),

            rule("PUT", "/api/bookings/{id}/driver-accept", DRIVER),
            rule("PUT", "/api/bookings/{id}/driver-reject", DRIVER),
            rule("PUT", "/api/bookings/{id}/driver-reached", DRIVER),
            rule("PUT", "/api/bookings/{id}/verify-otp", DRIVER),
            rule("PUT", "/api/bookings/{id}/start", DRIVER),
            rule("PUT", "/api/bookings/{id}/complete", DRIVER),

            // ADMIN ONLY
            rule("GET", "/api/bookings", ADMIN),
            rule("GET", "/api/bookings/{id}", ADMIN),
            rule("GET", "/api/bookings/status/**", ADMIN),
            rule("GET", "/api/bookings/analytics/**", ADMIN),
            rule("PUT", "/api/bookings/{id}/accept", ADMIN),
            // Also ADMIN by default (not listed): /api/admin/**, /api/vehicles/**,
            // POST/PUT/DELETE /api/drivers/{id}, GET /api/payments,
            // PUT /api/bookings/{id}/assign, PUT /api/bookings/{id}/confirmation-sent
            rule("GET", "/api/admin/**", ADMIN)
    );

    private AccessRules() {
    }

    public static Set<String> rolesFor(
            String method,
            String path) {

        PathContainer container = PathContainer.parsePath(path);

        for (Rule rule : RULES) {
            if (rule.matches(method, container)) {
                return rule.roles();
            }
        }

        // Any unmatched API endpoint is ADMIN-only
        return ADMIN;
    }
}

