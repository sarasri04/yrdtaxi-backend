package com.yrdtaxi.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Set;

/**
 * Checks the "Authorization: Bearer <jwt>" header on every /api request and
 * enforces {@link AccessRules}. Responds 401 when a login is needed (missing,
 * invalid or expired token) and 403 when the user's role is not allowed.
 */
@Component
public class JwtAuthInterceptor implements HandlerInterceptor {

    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthInterceptor(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {

        // CORS preflight carries no Authorization header.
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String path = request.getRequestURI().substring(request.getContextPath().length());
        Set<String> allowedRoles = AccessRules.rolesFor(request.getMethod(), path);

        AuthUser user = readUser(request);

        if (user != null) {
            request.setAttribute(AuthUser.REQUEST_ATTRIBUTE, user);
        }

        if (allowedRoles.isEmpty()) {
            return true;
        }

        if (user == null) {
            return reject(response, HttpStatus.UNAUTHORIZED, "Please log in to continue");
        }

        if (!allowedRoles.contains(user.role())) {
            return reject(response, HttpStatus.FORBIDDEN, "You do not have permission for this action");
        }

        return true;
    }


private AuthUser readUser(HttpServletRequest request) {
    String header = request.getHeader("Authorization");

    if (header == null || !header.startsWith(BEARER)) {
        return null;
    }

    AuthUser user = jwtService.parse(
            header.substring(BEARER.length()).trim()
    );

    if (user == null || user.role() == null) {
        return null;
    }

    String role = user.role().trim().toUpperCase();

    if ("USER".equals(role)) {
        role = "CUSTOMER";
    }

    if (!Set.of("ADMIN", "DRIVER", "CUSTOMER").contains(role)) {
        return null;
    }

    return new AuthUser(
            user.id(),
            user.email(),
            user.name(),
            role,
            user.phone()
    );
}


    private static boolean reject(HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType("text/plain;charset=UTF-8");
        response.getWriter().write(message);
        return false;
    }
}
