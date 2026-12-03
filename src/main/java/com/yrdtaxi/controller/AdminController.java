package com.yrdtaxi.controller;

import com.yrdtaxi.service.AdminService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Admin-only overviews (no rule in AccessRules, so ADMIN-only by default). */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    @Autowired
    private AdminService adminService;

    // Counts for the admin dashboard
    @GetMapping("/summary")
    public Map<String, Object> summary() {
        return adminService.getSummary();
    }

    // { drivers: [...], vehicles: [...] } with availability
    @GetMapping("/fleet")
    public Map<String, Object> fleet() {
        return adminService.getFleet();
    }

    // Registered customers + everyone who booked, with totals
    @GetMapping("/customers")
    public List<Map<String, Object>> customers() {
        return adminService.getCustomers();
    }
}
