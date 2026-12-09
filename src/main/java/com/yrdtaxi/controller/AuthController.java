package com.yrdtaxi.controller;


import com.yrdtaxi.dto.LoginRequest;
import com.yrdtaxi.dto.RegisterRequest;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.JwtService;
import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.service.OtpService;
import com.yrdtaxi.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import com.yrdtaxi.util.PhoneNumbers;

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

    private static final String INVALID_LOGIN = "Invalid email/mobile or password";

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private OtpService otpService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RateLimiter rateLimiter;

    /**
     * Step 1 of registration: send a verification code to the mobile number.
     * { phone } → 200 { message } · 400 invalid number · 409 already registered / too soon
     * · 429 too many requests (per client address, and per mobile number).
     */
    @PostMapping("/register/send-otp")
    public ResponseEntity<?> sendRegisterOtp(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        try {
            // Every attempt counts, so the "already registered" answer can't be
            // used to check many numbers either.
            rateLimiter.check(RateLimiter.OTP_PER_IP_HOUR, RateLimiter.clientKey(request));
        } catch (ApiException e) {
            return ResponseEntity.status(e.getStatus()).body(e.getMessage());
        }

        String phone = PhoneNumbers.normalize(body == null ? null : body.get("phone"));

        if (phone == null) {
            return ResponseEntity.badRequest().body("Please enter a valid 10-digit mobile number");
        }

        User existing = userRepo.findByPhone(phone);
        if (existing != null && existing.hasPassword()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body("This mobile number is already registered. Please log in.");
        }

        try {
            // Protects the phone's owner from SMS spam, from any number of addresses.
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_HOUR, phone);
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_DAY, phone);
            otpService.send(phone);
        } catch (ApiException e) {
            return ResponseEntity.status(e.getStatus()).body(e.getMessage());
        }

        return ResponseEntity.ok(Map.of("message", "Verification code sent to " + phone));
    }

    /**
     * Step 2: { name, phone, otp, password, role, email? }.
     * Mobile is required and verified by the code; email is optional.
     * If a guest already booked with this mobile, their auto-created profile
     * (and its booking history) becomes this account instead of a duplicate.
     */
    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegisterRequest request) {

        String name = trim(request.getName());
        String email = trim(request.getEmail());
        String password = request.getPassword();

        if (name.isEmpty()) {
            return ResponseEntity.badRequest().body("Name is required");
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

        String phone = PhoneNumbers.normalize(request.getPhone());
        if (phone == null) {
            return ResponseEntity.badRequest().body("Please enter a valid 10-digit mobile number");
        }

        // Existing profile for this mobile: a registered account → log in instead;
        // a guest profile (no password) → this registration takes it over.
        User user = userRepo.findByPhone(phone);

        if (user != null && user.hasPassword()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body("This mobile number is already registered. Please log in.");
        }

        if (user != null && !role.equals(user.getRole())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body("This mobile number already has a " + user.getRole().toLowerCase(Locale.ROOT)
                            + " profile. Please register as " + user.getRole().toLowerCase(Locale.ROOT)
                            + " or call YRD TAXI support.");
        }

        if (!email.isEmpty()) {
            Long ownId = user == null ? null : user.getId();
            boolean emailTaken = userRepo.findAllByEmailIgnoreCase(email).stream()
                    .anyMatch(u -> !u.getId().equals(ownId));
            if (emailTaken) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body("Email already registered");
            }
        }

        try {
            otpService.verify(phone, request.getOtp());
        } catch (ApiException e) {
            return ResponseEntity.status(e.getStatus()).body(e.getMessage());
        }

        boolean claimed = user != null;
        if (user == null) {
            user = new User();
            user.setPhone(phone);
            user.setRole(role);
        }

        // The verified owner's details replace what was typed on guest bookings.
        user.setName(name);
        user.setEmail(email.isEmpty() ? null : email);
        user.setPassword(passwordEncoder.encode(password));

        User savedUser = userRepo.save(user);

        Map<String, Object> response = userDetails(savedUser);
        response.put("message", claimed
                ? "Registered. Your earlier bookings with this mobile are in your account."
                : "Register successful");

        return ResponseEntity.ok(response);
    }

    /** { email, password }: "email" may also be the mobile number. */
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {

        String login = trim(request.getEmail());
        String password = request.getPassword();

        if (login.isEmpty() || password == null || password.isEmpty()) {
            return ResponseEntity.badRequest().body("Email/mobile and password are required");
        }

        User user;
        if (login.contains("@")) {
            user = userRepo.findByEmail(login);
        } else {
            String phone = PhoneNumbers.normalize(login);
            user = phone == null ? null : userRepo.findByPhone(phone);
        }

        // Same message for unknown login and wrong password, so the API
        // does not reveal which emails / mobiles are registered.
        if (user == null || !passwordMatches(user, password)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(INVALID_LOGIN);
        }

        Map<String, Object> response = userDetails(user);
        response.put("message", "Login successful");
        response.put("token", jwtService.generateToken(user));

        return ResponseEntity.ok(response);
    }

    private static Map<String, Object> userDetails(User user) {
        Map<String, Object> response = new HashMap<>();
        response.put("id", user.getId());
        response.put("name", user.getName());
        response.put("email", user.getEmail());
        response.put("phone", user.getPhone());
        response.put("role", user.getRole());
        return response;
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
