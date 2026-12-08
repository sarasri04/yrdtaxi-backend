package com.yrdtaxi.security;

/**
 * The logged-in user, read from a verified JWT.
 * Available in controllers via {@link AuthUser#from(jakarta.servlet.http.HttpServletRequest)}.
 */
public record AuthUser(Long id, String email, String name, String role) {

    public static final String REQUEST_ATTRIBUTE = "authUser";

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
    public boolean canAccessBooking(String customerEmail) {
        if (isAdmin()) return true;
        return email != null
                && customerEmail != null
                && customerEmail.trim().equalsIgnoreCase(email.trim());
    }
}
