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
}
