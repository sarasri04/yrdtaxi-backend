package com.yrdtaxi.security;

import com.yrdtaxi.model.Booking;
import com.yrdtaxi.util.PhoneNumbers;

import java.util.Objects;

/**
 * The logged-in user, read from a verified JWT.
 * Available in controllers via {@link AuthUser#from(jakarta.servlet.http.HttpServletRequest)}.
 * {@code phone} is the account's OTP-verified mobile (10 digits) or null.
 */
public record AuthUser(Long id, String email, String name, String role, String phone) {

    public static final String REQUEST_ATTRIBUTE = "authUser";

    public AuthUser(Long id, String email, String name, String role) {
        this(id, email, name, role, null);
    }

    public static AuthUser from(jakarta.servlet.http.HttpServletRequest request) {
        return (AuthUser) request.getAttribute(REQUEST_ATTRIBUTE);
    }

    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    /**
     * True when this user may see / act on a booking made with {@code customerEmail}:
     * admins always; everyone else only when it is their own account email.
     */
    public boolean ownsEmail(String customerEmail) {
        if (isAdmin()) return true;
        return email != null
                && !email.isBlank()
                && customerEmail != null
                && customerEmail.trim().equalsIgnoreCase(email.trim());
    }

    /**
     * True when the booking is this customer's: linked to their profile, or made
     * with their account email or their (OTP-verified) mobile. Admins always.
     */
    public boolean canAccessBooking(Booking booking) {
        if (isAdmin()) return true;
        if (booking == null) return false;
        return (id != null && Objects.equals(id, booking.getCustomerUserId()))
                || ownsEmail(booking.getCustomerEmail())
                || (phone != null && PhoneNumbers.same(phone, booking.getCustomerPhone()));
    }
}
