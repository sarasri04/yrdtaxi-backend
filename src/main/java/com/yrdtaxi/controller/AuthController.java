package com.yrdtaxi.controller;


import com.yrdtaxi.dto.LoginRequest;
import com.yrdtaxi.dto.RegisterRequest;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.JwtService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import com.yrdtaxi.security.JwtService;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(origins = "http://localhost:3000")
public class AuthController {

    // Roles a user may choose when signing up. ADMIN accounts must be
    // created directly in the database by an existing administrator.
    private static final Set<String> SELF_REGISTER_ROLES = Set.of("CUSTOMER", "DRIVER");

    private static final int MIN_PASSWORD_LENGTH = 6;

    private static final String INVALID_LOGIN = "Invalid email or password";

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest request) {

        String name = trim(request.getName());
        String email = trim(request.getEmail());
        String password = request.getPassword();

        if (name.isEmpty() || email.isEmpty()) {
            return ResponseEntity.badRequest().body("Name and email are required");
        }

        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            return ResponseEntity.badRequest()
                    .body("Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }

        String role = trim(request.getRole()).toUpperCase(Locale.ROOT);

        if (role.isEmpty()) {
            role = "CUSTOMER";
        }

        if ("ADMIN".equals(role)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Admin accounts cannot be created through registration");
        }

        if (!SELF_REGISTER_ROLES.contains(role)) {
            return ResponseEntity.badRequest().body("Invalid role");
        }

        if (userRepo.findByEmail(email) != null) {
            return ResponseEntity.badRequest().body("Email already registered");
        }

        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setRole(role);

        User savedUser = userRepo.save(user);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "Register successful");
        response.put("id", savedUser.getId());
        response.put("name", savedUser.getName());
        response.put("email", savedUser.getEmail());
        response.put("role", savedUser.getRole());

        return ResponseEntity.ok(response);
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {

        String email = trim(request.getEmail());
        String password = request.getPassword();

        if (email.isEmpty() || password == null || password.isEmpty()) {
            return ResponseEntity.badRequest().body("Email and password are required");
        }

        User user = userRepo.findByEmail(email);

        // Same message for unknown email and wrong password, so the API
        // does not reveal which emails are registered.
        if (user == null || !passwordMatches(user, password)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(INVALID_LOGIN);
        }

        Map<String, Object> response = new HashMap<>();
        response.put("message", "Login successful");
        response.put("id", user.getId());
        response.put("name", user.getName());
        response.put("email", user.getEmail());
        response.put("role", user.getRole());
        response.put("token", jwtService.generateToken(user));

        return ResponseEntity.ok(response);
    }

    // Checks the password against the stored BCrypt hash. Accounts created
    // before hashing was added still hold a plain-text password: if it matches,
    // it is replaced with a hash so the plain text is gone after one login.
    private boolean passwordMatches(User user, String rawPassword) {
        String stored = user.getPassword();

        if (stored == null || stored.isEmpty()) {
            return false;
        }

        if (isBcryptHash(stored)) {
            return passwordEncoder.matches(rawPassword, stored);
        }

        if (!stored.equals(rawPassword)) {
            return false;
        }

        user.setPassword(passwordEncoder.encode(rawPassword));
        userRepo.save(user);
        return true;
    }

    private static boolean isBcryptHash(String value) {
        return value.length() == 60
                && (value.startsWith("$2a$") || value.startsWith("$2b$") || value.startsWith("$2y$"));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
