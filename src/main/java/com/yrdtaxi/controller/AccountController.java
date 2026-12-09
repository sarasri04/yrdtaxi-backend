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

    /** { phone } → sends a code to add this mobile to an account that has none. */
    @PostMapping("/phone/send-otp")
    public Map<String, Object> sendAddPhoneCode(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        String raw = body == null ? null : body.get("phone");

        // Same limits as registration codes (each one is an SMS).
        rateLimiter.check(RateLimiter.OTP_PER_IP_HOUR, RateLimiter.clientKey(request));
        String phone = PhoneNumbers.normalize(raw);
        if (phone != null) {
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_HOUR, phone);
            rateLimiter.check(RateLimiter.OTP_PER_PHONE_DAY, phone);
        }

        accountService.sendAddPhoneCode(AuthUser.from(request), raw);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Verification code sent to " + phone);
        return res;
    }

    /**
     * { phone, otp } → saves the mobile. Returns the account details and a new
     * token (the token carries the verified mobile, used to find the customer's
     * bookings), in the same shape as login.
     */
    @PutMapping("/phone")
    public Map<String, Object> addPhone(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {

        User user = accountService.addPhone(
                AuthUser.from(request),
                body == null ? null : body.get("phone"),
                body == null ? null : body.get("otp"));

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Mobile number added");
        res.put("id", user.getId());
        res.put("name", user.getName());
        res.put("email", user.getEmail());
        res.put("phone", user.getPhone());
        res.put("role", user.getRole());
        res.put("token", jwtService.generateToken(user));
        return res;
    }
}
