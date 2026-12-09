package com.yrdtaxi.controller;

import com.yrdtaxi.security.RateLimiter;
import com.yrdtaxi.service.CustomerProfileService;

import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers")
@CrossOrigin(origins = "http://localhost:3000")
public class CustomerController {

    @Autowired
    private CustomerProfileService customerProfileService;

    @Autowired
    private RateLimiter rateLimiter;

    // PUBLIC: pre-fill the booking form from a mobile number.
    // Returns { found, name, maskedEmail } only — never the full email or bookings.
    // Rate-limited per client so numbers can't be tried in bulk (429 when exceeded).
    @GetMapping("/lookup")
    public Map<String, Object> lookup(@RequestParam String phone, HttpServletRequest request) {
        String client = RateLimiter.clientKey(request);
        rateLimiter.check(RateLimiter.LOOKUP_PER_IP_MINUTE, client);
        rateLimiter.check(RateLimiter.LOOKUP_PER_IP_HOUR, client);
        return customerProfileService.lookup(phone);
    }
}
