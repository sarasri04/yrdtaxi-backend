package com.yrdtaxi.controller;

import com.yrdtaxi.model.User;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.security.JwtService;
import com.yrdtaxi.security.RateLimiter;
import com.yrdtaxi.service.AccountService;
import com.yrdtaxi.util.PhoneNumbers;

import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/** The logged-in customer's own account (CUSTOMER and ADMIN, see AccessRules). */
@RestController
@RequestMapping("/api/account")
@CrossOrigin(origins = "http://localhost:3000")
public class AccountController {

    @Autowired
    private AccountService accountService;

    @Autowired
    private RateLimiter rateLimiter;

    @Autowired
    private JwtService jwtService;

    /**
     * { phone, currentPassword? } → sends a code to the new mobile.
     * currentPassword is required when the account already has a mobile (change).
     */
    @PostMapping("/phone/send-otp")
    public Map<String, Object> sendPhoneCode(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        AuthUser caller = AuthUser.from(request);
        String raw = value(body, "phone");

        limitPerAccount(caller);
        // Same limits as registration codes (each one is an SMS).
        rateLimiter.check(RateLimiter.OTP_PER_IP_HOUR, RateLimiter.clientKey(request));
        String phone = PhoneNumbers.normalize(raw);
        if (phone != null) {
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_HOUR, phone);
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_DAY, phone);
        }

        accountService.sendPhoneCode(caller, raw, value(body, "currentPassword"));

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Verification code sent to " + phone);
        return res;
    }

    /**
     * { phone, otp, currentPassword? } → adds or changes the mobile. Returns the
     * account details and a new token (the token carries the verified mobile, used
     * to find the customer's bookings), in the same shape as login.
     */
    @PutMapping("/phone")
    public Map<String, Object> savePhone(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        AuthUser caller = AuthUser.from(request);
        limitPerAccount(caller);

        User user = accountService.savePhone(
                caller,
                value(body, "phone"),
                value(body, "otp"),
                value(body, "currentPassword"));

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Mobile number saved");
        res.put("id", user.getId());
        res.put("name", user.getName());
        res.put("email", user.getEmail());
        res.put("phone", user.getPhone());
        res.put("role", user.getRole());
        res.put("token", jwtService.generateToken(user));
        return res;
    }

    private void limitPerAccount(AuthUser caller) {
        if (caller != null && caller.id() != null) {
            rateLimiter.check(RateLimiter.ACCOUNT_PHONE_PER_USER_HOUR, String.valueOf(caller.id()));
        }
    }

    private static String value(Map<String, String> body, String key) {
        return body == null ? null : body.get(key);
    }
}
