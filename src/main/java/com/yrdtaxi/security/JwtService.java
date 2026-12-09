package com.yrdtaxi.security;

import com.yrdtaxi.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    // HS256 needs a key of at least 256 bits.
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final long expirationMs;

    public JwtService(
            @Value("${jwt.secret:}") String secret,
            @Value("${jwt.expiration-ms:86400000}") long expirationMs) {

        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);

        if (secretBytes.length >= MIN_SECRET_BYTES) {
            this.key = Keys.hmacShaKeyFor(secretBytes);
        } else {
            if (!secret.isEmpty()) {
                log.warn("jwt.secret is shorter than {} bytes and was ignored.", MIN_SECRET_BYTES);
            }
            log.warn("No JWT_SECRET set: using a random key. All users are logged out "
                    + "whenever the backend restarts. Set JWT_SECRET for production.");
            this.key = Keys.secretKeyFor(SignatureAlgorithm.HS256);
        }

        this.expirationMs = expirationMs;
    }

    public String generateToken(User user) {
        Date now = new Date();

        return Jwts.builder()
                .setSubject(user.getEmail())
                .claim("uid", user.getId())
                .claim("name", user.getName())
                .claim("role", user.getRole())
                // only OTP-verified mobiles are stored on accounts that can log in
                .claim("phone", user.getPhone())
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + expirationMs))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** Returns the user in the token, or null if the token is invalid or expired. */
    public AuthUser parse(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();

            Number uid = claims.get("uid", Number.class);

            return new AuthUser(
                    uid == null ? null : uid.longValue(),
                    claims.getSubject(),
                    claims.get("name", String.class),
                    claims.get("role", String.class),
                    claims.get("phone", String.class));
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
