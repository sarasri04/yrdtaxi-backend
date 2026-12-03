package com.yrdtaxi.controller;

import com.yrdtaxi.dto.DriverLocationDTO;
import com.yrdtaxi.dto.DriverRequest;
import com.yrdtaxi.service.AdminService;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;
import com.yrdtaxi.model.DriverLocation;
import com.yrdtaxi.repository.DriverLocationRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.service.DriverService;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Driver APIs. Endpoints with a driver {id} check that a DRIVER caller owns
 * that record (admins may use any id). Drivers find their own id via GET /me.
 */
@RestController
@RequestMapping("/api/drivers")
public class DriverController {

    @Autowired
    private DriverService driverService;

    @Autowired
    private DriverLocationRepository locationRepo;

    @Autowired
    private AdminService adminService;

    // ADMIN: { name, phone, licenseNumber, accountEmail? }
    @PostMapping
    public Driver addDriver(@RequestBody DriverRequest request) {
        return adminService.createDriver(request);
    }

    // ADMIN
    @PutMapping("/{id}")
    public Driver updateDriver(@PathVariable Long id, @RequestBody DriverRequest request) {
        return adminService.updateDriver(id, request);
    }

    // ADMIN — refused (409) if the driver has bookings
    @DeleteMapping("/{id}")
    public void deleteDriver(@PathVariable Long id) {
        adminService.deleteDriver(id);
    }

    @GetMapping
    public List<Driver> getAllDrivers() {
        return driverService.getAllDrivers();
    }

    // LOGGED-IN DRIVER'S OWN RECORD (created on first call)
    @GetMapping("/me")
    public Driver getMe(HttpServletRequest request) {
        return driverService.getOrCreateForUser(AuthUser.from(request));
    }

    @GetMapping("/{id}")
    public Driver getDriver(@PathVariable Long id) {
        return driverService.getDriverById(id);
    }

    @PutMapping("/{id}/availability")
    public Driver updateAvailability(
            @PathVariable Long id,
            @RequestParam boolean available,
            HttpServletRequest request
    ) {
        driverService.getOwnedDriver(id, AuthUser.from(request));
        return driverService.updateAvailability(id, available);
    }

    @PostMapping("/location")
    public DriverLocation updateLocation(
            @RequestBody DriverLocationDTO dto,
            HttpServletRequest request) {

        Driver driver = driverService.getOwnedDriver(
                dto.getDriverId(), AuthUser.from(request));

        DriverLocation location = new DriverLocation();
        location.setDriver(driver);
        location.setLatitude(dto.getLatitude());
        location.setLongitude(dto.getLongitude());
        location.setTimestamp(java.time.LocalDateTime.now());

        return locationRepo.save(location);
    }

    @GetMapping("/location")
    public List<DriverLocation> getAllLocations() {
        return locationRepo.findAll();
    }

    @GetMapping("/{id}/rating")
    public double getDriverRating(@PathVariable Long id) {
        return driverService.getDriverRating(id);
    }

    @GetMapping("/{id}/location")
    public DriverLocation getDriverLocation(@PathVariable Long id) {
        return locationRepo.findAll()
                .stream()
                .filter(l -> l.getDriver().getId().equals(id))
                .reduce((first, second) -> second)
                .orElseThrow(() -> new RuntimeException("Location not found"));
    }

    // ALL TRIPS OF THE DRIVER, NEWEST FIRST
    @GetMapping("/{id}/bookings")
    public List<Booking> getDriverBookings(
            @PathVariable Long id,
            HttpServletRequest request) {

        return driverService.getDriverBookings(
                driverService.getOwnedDriver(id, AuthUser.from(request)));
    }

    @GetMapping("/{id}/completed-trips")
    public List<Booking> getCompletedTrips(
            @PathVariable Long id,
            HttpServletRequest request) {

        return driverService.getCompletedTrips(
                driverService.getOwnedDriver(id, AuthUser.from(request)));
    }

    /**
     * { totalEarnings, todayEarnings, completedTrips, todayTrips, totalKm }.
     * Earnings = fare without tolls, over completed trips.
     */
    @GetMapping("/{id}/earnings")
    public Map<String, Object> getDriverEarnings(
            @PathVariable Long id,
            HttpServletRequest request) {

        return driverService.getDriverEarnings(
                driverService.getOwnedDriver(id, AuthUser.from(request)));
    }

    @PutMapping("/{id}/online")
    public Driver goOnline(
            @PathVariable Long id,
            HttpServletRequest request) {

        return driverService.goOnline(
                driverService.getOwnedDriver(id, AuthUser.from(request)));
    }

    @PutMapping("/{id}/offline")
    public Driver goOffline(
            @PathVariable Long id,
            HttpServletRequest request) {

        return driverService.goOffline(
                driverService.getOwnedDriver(id, AuthUser.from(request)));
    }
}
