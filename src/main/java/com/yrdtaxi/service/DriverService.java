package com.yrdtaxi.service;


import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;
import com.yrdtaxi.model.DriverLocation;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.DriverLocationRepository;
import com.yrdtaxi.repository.DriverRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.util.DistanceCalculator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DriverService {

    @Autowired
    private DriverRepository driverRepo;
    
    @Autowired
    private BookingRepository bookingRepo;
    
    @Autowired
    private DriverLocationRepository locationRepo;

    @Autowired
    private RatingService ratingService;

    public Driver addDriver(Driver driver) {
        return driverRepo.save(driver);
    }

    public List<Driver> getAllDrivers() {
        return driverRepo.findAll();
    }

    public Driver getDriverById(Long driverId) {
        return driverRepo.findById(driverId)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
    }

    // ============================================================
    // LOGGED-IN DRIVER
    // ============================================================

    /**
     * The driver record of the logged-in DRIVER user. Created on first use,
     * so a newly registered driver gets a record without admin action.
     */
    public Driver getOrCreateForUser(AuthUser user) {

        if (user == null || !"DRIVER".equals(user.role())) {
            throw ApiException.notFound("No driver profile for this account");
        }

        return driverRepo.findByUserId(user.id())
                .orElseGet(() -> {
                    Driver driver = new Driver();
                    driver.setUserId(user.id());
                    driver.setName(user.name());
                    driver.setAvailable(true);
                    driver.setOnline(false);
                    return driverRepo.save(driver);
                });
    }

    /** Drivers may only act on their own record; admins on any. */
    public void checkOwner(AuthUser user, Driver driver) {

        if (user != null && user.isAdmin()) {
            return;
        }

        if (user == null
                || driver == null
                || driver.getUserId() == null
                || !driver.getUserId().equals(user.id())) {
            throw ApiException.forbidden("This is not your driver account");
        }
    }

    /** Loads a driver and checks the caller owns it. */
    public Driver getOwnedDriver(Long driverId, AuthUser user) {
        Driver driver = getDriverById(driverId);
        checkOwner(user, driver);
        return driver;
    }

    // ============================================================
    // TRIP / EARNINGS HELPERS
    // ============================================================

    /**
     * A trip is finished when the ride was completed. Paid trips count only
     * if they also ended (older data marked prepaid, never-run trips as PAID).
     */
    public static boolean isFinished(Booking b) {
        return "COMPLETED".equals(b.getStatus())
                || ("PAID".equals(b.getStatus()) && b.getEndTime() != null);
    }

    /** What the driver earns for a trip: the fare without tolls (no GST is charged today). */
    public static double driverShare(Booking b) {
        double tolls = b.getTollFees() == null ? 0.0 : b.getTollFees();
        return Math.max(0.0, b.getTotalFare() - tolls);
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public Driver updateAvailability(Long id, boolean available) {
        Driver driver = getDriverById(id);
        driver.setAvailable(available);
        return driverRepo.save(driver);
    }

    public Driver findNearestDriver(double userLat, double userLng) {

        List<DriverLocation> locations = locationRepo.findAll();

        Driver nearestDriver = null;
        double minDistance = Double.MAX_VALUE;

        for (DriverLocation loc : locations) {

            if (loc.getDriver() == null) continue;

            Driver driver = loc.getDriver();

            if (!driver.isAvailable()) continue;

            double distance = DistanceCalculator.calculate(
                    userLat, userLng,
                    loc.getLatitude(), loc.getLongitude()
            );

            if (distance < minDistance) {
                minDistance = distance;
                nearestDriver = driver;
            }
        }

        return nearestDriver;
    }

    public double getDriverRating(Long driverId) {
        return ratingService.getAverageRating(driverId);
    }
    
    /** Newest first. */
    public List<Booking> getDriverBookings(Driver driver) {

        List<Booking> bookings = new ArrayList<>(bookingRepo.findByDriver(driver));

        bookings.sort(Comparator.comparing(
                Booking::getId,
                Comparator.nullsLast(Comparator.reverseOrder())));

        return bookings;
    }

    public List<Booking> getCompletedTrips(Driver driver) {

        return getDriverBookings(driver).stream()
                .filter(DriverService::isFinished)
                .toList();
    }

    /**
     * Earnings summary for the driver: fare without tolls, over finished trips.
     * "Today" uses the ride end time (server date).
     */
    public Map<String, Object> getDriverEarnings(Driver driver) {

        List<Booking> trips = getCompletedTrips(driver);
        LocalDate today = LocalDate.now();

        List<Booking> todayTrips = trips.stream()
                .filter(b -> b.getEndTime() != null
                        && b.getEndTime().toLocalDate().equals(today))
                .toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalEarnings",
                round2(trips.stream().mapToDouble(DriverService::driverShare).sum()));
        summary.put("todayEarnings",
                round2(todayTrips.stream().mapToDouble(DriverService::driverShare).sum()));
        summary.put("completedTrips", trips.size());
        summary.put("todayTrips", todayTrips.size());
        summary.put("totalKm",
                round2(trips.stream().mapToDouble(Booking::getDistance).sum()));

        return summary;
    }

    public Driver goOnline(Driver driver) {

        driver.setOnline(true);
        driver.setLastSeen(LocalDateTime.now());

        return driverRepo.save(driver);
    }

    public Driver goOffline(Driver driver) {

        driver.setOnline(false);
        driver.setLastSeen(LocalDateTime.now());

        return driverRepo.save(driver);
    }
}




