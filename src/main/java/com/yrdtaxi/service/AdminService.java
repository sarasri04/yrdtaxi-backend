package com.yrdtaxi.service;

import com.yrdtaxi.dto.DriverRequest;
import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;
import com.yrdtaxi.model.PaymentStatus;
import com.yrdtaxi.model.User;
import com.yrdtaxi.model.Vehicle;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.DriverRepository;
import com.yrdtaxi.repository.PaymentRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.repository.VehicleRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Admin business rules: fleet (drivers + cars) and their availability,
 * assigning a driver and a car to a booking, booking confirmation,
 * dashboard summary and customer list.
 */
@Service
public class AdminService {

    /** A booking in one of these statuses keeps its driver and car busy. */
    public static final Set<String> ACTIVE_TRIP_STATUSES =
            Set.of("DRIVER_ASSIGNED", "ACCEPTED", "DRIVER_REACHED", "STARTED");

    /** Statuses in which admin may (re)assign driver and car. */
    private static final Set<String> ASSIGNABLE_STATUSES =
            Set.of("REQUESTED", "DRIVER_ASSIGNED", "ACCEPTED");

    public static final Set<String> CAB_TYPES = Set.of("SWIFT", "DZIRE", "SUV", "ERTIGA");

    public static final Set<String> VEHICLE_STATUSES = Set.of("ACTIVE", "SERVICE", "INACTIVE");

    @Autowired
    private BookingRepository bookingRepo;

    @Autowired
    private DriverRepository driverRepo;

    @Autowired
    private VehicleRepository vehicleRepo;

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private PaymentRepository paymentRepo;

    // ============================================================
    // FLEET
    // ============================================================

    private List<Booking> activeTrips() {
        return bookingRepo.findByStatusIn(ACTIVE_TRIP_STATUSES);
    }

    /** driverId -> active booking id */
    private Map<Long, Long> busyDrivers(List<Booking> active) {
        Map<Long, Long> busy = new HashMap<>();
        for (Booking b : active) {
            if (b.getDriver() != null) {
                busy.put(b.getDriver().getId(), b.getId());
            }
        }
        return busy;
    }

    /** vehicleId -> active booking id */
    private Map<Long, Long> busyVehicles(List<Booking> active) {
        Map<Long, Long> busy = new HashMap<>();
        for (Booking b : active) {
            if (b.getVehicle() != null) {
                busy.put(b.getVehicle().getId(), b.getId());
            }
        }
        return busy;
    }

    private static String vehicleStatus(Vehicle v) {
        return v.getVehicleStatus() == null ? "ACTIVE" : v.getVehicleStatus();
    }

    /**
     * Drivers and cars with their current availability.
     * Driver availability: ON_TRIP (has an active booking) or AVAILABLE.
     * Car availability: ON_TRIP, AVAILABLE, IN_SERVICE or INACTIVE.
     */
    public Map<String, Object> getFleet() {

        List<Booking> active = activeTrips();
        Map<Long, Long> busyDrivers = busyDrivers(active);
        Map<Long, Long> busyVehicles = busyVehicles(active);

        Map<Long, String> userEmails = new HashMap<>();
        for (User u : userRepo.findByRole("DRIVER")) {
            userEmails.put(u.getId(), u.getEmail());
        }

        List<Map<String, Object>> drivers = new ArrayList<>();
        for (Driver d : driverRepo.findAll()) {
            Map<String, Object> row = new LinkedHashMap<>();
            Long bookingId = busyDrivers.get(d.getId());
            row.put("id", d.getId());
            row.put("name", d.getName());
            row.put("phone", d.getPhone());
            row.put("licenseNumber", d.getLicenseNumber());
            row.put("online", Boolean.TRUE.equals(d.getOnline()));
            row.put("lastSeen", d.getLastSeen());
            row.put("accountEmail", d.getUserId() == null ? null : userEmails.get(d.getUserId()));
            row.put("currentBookingId", bookingId);
            row.put("availability", bookingId != null ? "ON_TRIP" : "AVAILABLE");
            drivers.add(row);
        }
        drivers.sort(Comparator.comparing(m -> String.valueOf(m.get("name")).toLowerCase(Locale.ROOT)));

        List<Map<String, Object>> vehicles = new ArrayList<>();
        for (Vehicle v : vehicleRepo.findAll()) {
            Map<String, Object> row = new LinkedHashMap<>();
            Long bookingId = busyVehicles.get(v.getId());
            String status = vehicleStatus(v);
            row.put("id", v.getId());
            row.put("vehicleNumber", v.getVehicleNumber());
            row.put("cabType", v.getCabType());
            row.put("brand", v.getBrand());
            row.put("model", v.getModel());
            row.put("color", v.getColor());
            row.put("fuelType", v.getFuelType());
            row.put("seatCapacity", v.getSeatCapacity());
            row.put("rcNumber", v.getRcNumber());
            row.put("insuranceNumber", v.getInsuranceNumber());
            row.put("permitNumber", v.getPermitNumber());
            row.put("vehicleStatus", status);
            row.put("currentBookingId", bookingId);
            row.put("availability",
                    !"ACTIVE".equals(status)
                            ? ("SERVICE".equals(status) ? "IN_SERVICE" : "INACTIVE")
                            : (bookingId != null ? "ON_TRIP" : "AVAILABLE"));
            vehicles.add(row);
        }
        vehicles.sort(Comparator.comparing(m -> String.valueOf(m.get("vehicleNumber"))));

        Map<String, Object> fleet = new LinkedHashMap<>();
        fleet.put("drivers", drivers);
        fleet.put("vehicles", vehicles);
        return fleet;
    }

    // ---------- drivers ----------

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }

    private Long resolveDriverAccount(String accountEmail, Long currentDriverId) {

        String email = clean(accountEmail);
        if (email.isEmpty()) {
            return null;
        }

        User user = userRepo.findByEmail(email);
        if (user == null) {
            throw ApiException.badRequest("No account found with email " + email
                    + ". Ask the driver to register as DRIVER first.");
        }
        if (!"DRIVER".equals(user.getRole())) {
            throw ApiException.badRequest("Account " + email + " is a " + user.getRole()
                    + " account, not a DRIVER account.");
        }

        driverRepo.findByUserId(user.getId()).ifPresent(other -> {
            if (!other.getId().equals(currentDriverId)) {
                throw ApiException.conflict("Account " + email
                        + " is already linked to driver " + other.getName() + " (#" + other.getId() + ").");
            }
        });

        return user.getId();
    }

    private void validateDriver(DriverRequest req) {
        if (clean(req.name()).isEmpty()) {
            throw ApiException.badRequest("Driver name is required");
        }
        if (!clean(req.phone()).replaceAll("\\D", "").matches("\\d{10,12}")) {
            throw ApiException.badRequest("Enter a valid 10-digit phone number");
        }
    }

    public Driver createDriver(DriverRequest req) {
        validateDriver(req);

        Driver driver = new Driver();
        driver.setName(clean(req.name()));
        driver.setPhone(clean(req.phone()));
        driver.setLicenseNumber(clean(req.licenseNumber()));
        driver.setUserId(resolveDriverAccount(req.accountEmail(), null));
        driver.setAvailable(true);
        driver.setOnline(false);
        return driverRepo.save(driver);
    }

    public Driver updateDriver(Long id, DriverRequest req) {
        validateDriver(req);

        Driver driver = driverRepo.findById(id)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        driver.setName(clean(req.name()));
        driver.setPhone(clean(req.phone()));
        driver.setLicenseNumber(clean(req.licenseNumber()));
        driver.setUserId(resolveDriverAccount(req.accountEmail(), id));
        return driverRepo.save(driver);
    }

    public void deleteDriver(Long id) {
        Driver driver = driverRepo.findById(id)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        if (bookingRepo.existsByDriver(driver)) {
            throw ApiException.conflict("Driver has bookings in history and cannot be deleted.");
        }
        driverRepo.delete(driver);
    }

    // ---------- vehicles ----------

    private void applyVehicle(Vehicle target, Vehicle req) {

        String number = clean(req.getVehicleNumber()).toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (number.isEmpty()) {
            throw ApiException.badRequest("Car number is required");
        }

        String cabType = clean(req.getCabType()).toUpperCase(Locale.ROOT);
        if (!CAB_TYPES.contains(cabType)) {
            throw ApiException.badRequest("Car type must be one of " + CAB_TYPES);
        }

        String status = clean(req.getVehicleStatus()).toUpperCase(Locale.ROOT);
        if (status.isEmpty()) {
            status = "ACTIVE";
        }
        if (!VEHICLE_STATUSES.contains(status)) {
            throw ApiException.badRequest("Status must be one of " + VEHICLE_STATUSES);
        }

        for (Vehicle other : vehicleRepo.findAll()) {
            if (!Objects.equals(other.getId(), target.getId())
                    && number.equalsIgnoreCase(clean(other.getVehicleNumber()).replaceAll("\\s+", ""))) {
                throw ApiException.conflict("Car " + number + " already exists");
            }
        }

        target.setVehicleNumber(number);
        target.setCabType(cabType);
        target.setVehicleStatus(status);
        target.setBrand(clean(req.getBrand()));
        target.setModel(clean(req.getModel()));
        target.setColor(clean(req.getColor()));
        target.setFuelType(clean(req.getFuelType()));
        target.setSeatCapacity(req.getSeatCapacity());
        target.setRcNumber(clean(req.getRcNumber()));
        target.setInsuranceNumber(clean(req.getInsuranceNumber()));
        target.setPermitNumber(clean(req.getPermitNumber()));
    }

    public Vehicle createVehicle(Vehicle req) {
        Vehicle vehicle = new Vehicle();
        applyVehicle(vehicle, req);
        return vehicleRepo.save(vehicle);
    }

    public Vehicle updateVehicle(Long id, Vehicle req) {
        Vehicle vehicle = vehicleRepo.findById(id)
                .orElseThrow(() -> ApiException.notFound("Car not found"));
        applyVehicle(vehicle, req);
        return vehicleRepo.save(vehicle);
    }

    public void deleteVehicle(Long id) {
        Vehicle vehicle = vehicleRepo.findById(id)
                .orElseThrow(() -> ApiException.notFound("Car not found"));
        if (bookingRepo.existsByVehicle(vehicle)) {
            throw ApiException.conflict("Car has bookings in history. Set its status to INACTIVE instead.");
        }
        vehicleRepo.delete(vehicle);
    }

    // ============================================================
    // ASSIGN DRIVER + CAR
    // ============================================================

    public Booking assign(Long bookingId, Long driverId, Long vehicleId) {

        if (driverId == null || vehicleId == null) {
            throw ApiException.badRequest("Choose both a driver and a car");
        }

        Booking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking not found"));

        if (!ASSIGNABLE_STATUSES.contains(booking.getStatus())) {
            throw ApiException.conflict("Booking #" + bookingId + " is " + booking.getStatus()
                    + " — driver and car can only be changed before the driver reaches pickup.");
        }

        Driver driver = driverRepo.findById(driverId)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        Vehicle vehicle = vehicleRepo.findById(vehicleId)
                .orElseThrow(() -> ApiException.notFound("Car not found"));

        List<Booking> active = activeTrips();

        for (Booking other : active) {
            if (other.getId().equals(bookingId)) {
                continue;
            }
            if (other.getDriver() != null && other.getDriver().getId().equals(driverId)) {
                throw ApiException.conflict(driver.getName() + " is already on booking #" + other.getId());
            }
            if (other.getVehicle() != null && other.getVehicle().getId().equals(vehicleId)) {
                throw ApiException.conflict("Car " + vehicle.getVehicleNumber()
                        + " is already on booking #" + other.getId());
            }
        }

        if (!"ACTIVE".equals(vehicleStatus(vehicle))) {
            throw ApiException.conflict("Car " + vehicle.getVehicleNumber() + " is " + vehicleStatus(vehicle));
        }

        Driver previous = booking.getDriver();
        boolean driverChanged = previous == null || !previous.getId().equals(driverId);
        boolean vehicleChanged = booking.getVehicle() == null
                || !booking.getVehicle().getId().equals(vehicleId);

        if (driverChanged) {
            if (previous != null) {
                previous.setAvailable(true);
                driverRepo.save(previous);
            }
            booking.setDriver(driver);
            // The new driver must accept the trip in the driver app.
            booking.setStatus("DRIVER_ASSIGNED");
        }

        driver.setAvailable(false);
        driverRepo.save(driver);

        booking.setVehicle(vehicle);

        if (driverChanged || vehicleChanged) {
            // Customer must be told about the new driver / car.
            booking.setConfirmationSentAt(null);
        }

        return bookingRepo.save(booking);
    }

    public Booking markConfirmationSent(Long bookingId) {
        Booking booking = bookingRepo.findById(bookingId)
                .orElseThrow(() -> ApiException.notFound("Booking not found"));
        booking.setConfirmationSentAt(LocalDateTime.now());
        return bookingRepo.save(booking);
    }

    // ============================================================
    // DASHBOARD SUMMARY
    // ============================================================

    private static LocalDate bookedOn(Booking b) {
        return b.getBookingTime() == null ? null : b.getBookingTime().toLocalDate();
    }

    public Map<String, Object> getSummary() {

        List<Booking> bookings = bookingRepo.findAll();
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);

        long requested = 0, active = 0, completedToday = 0, cancelled = 0,
                bookedToday = 0, notConfirmed = 0, unpaidCompleted = 0;
        double revenueToday = 0, revenueMonth = 0, revenueTotal = 0, outstanding = 0;

        for (Booking b : bookings) {
            String status = b.getStatus();
            boolean paid = Boolean.TRUE.equals(b.getPaid());

            if ("REQUESTED".equals(status)) requested++;
            if (ACTIVE_TRIP_STATUSES.contains(status)) active++;
            if ("CANCELLED".equals(status)) cancelled++;
            if (today.equals(bookedOn(b))) bookedToday++;

            if (b.getEndTime() != null && b.getEndTime().toLocalDate().equals(today)
                    && ("COMPLETED".equals(status) || "PAID".equals(status))) {
                completedToday++;
            }

            if (ACTIVE_TRIP_STATUSES.contains(status)
                    && b.getVehicle() != null
                    && b.getConfirmationSentAt() == null) {
                notConfirmed++;
            }

            if ("COMPLETED".equals(status) && !paid) {
                unpaidCompleted++;
                outstanding += b.getTotalFare();
            }

            if (paid) {
                revenueTotal += b.getTotalFare();
                LocalDate day = b.getEndTime() != null ? b.getEndTime().toLocalDate() : bookedOn(b);
                if (day != null && day.equals(today)) revenueToday += b.getTotalFare();
                if (day != null && !day.isBefore(monthStart)) revenueMonth += b.getTotalFare();
            }
        }

        Map<String, Object> fleet = getFleet();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> drivers = (List<Map<String, Object>>) fleet.get("drivers");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> vehicles = (List<Map<String, Object>>) fleet.get("vehicles");

        Map<String, Object> s = new LinkedHashMap<>();
        s.put("totalBookings", bookings.size());
        s.put("bookedToday", bookedToday);
        s.put("awaitingAssignment", requested);
        s.put("activeTrips", active);
        s.put("notConfirmed", notConfirmed);
        s.put("completedToday", completedToday);
        s.put("cancelled", cancelled);
        s.put("unpaidCompleted", unpaidCompleted);
        s.put("outstandingAmount", round2(outstanding));
        s.put("revenueToday", round2(revenueToday));
        s.put("revenueMonth", round2(revenueMonth));
        s.put("revenueTotal", round2(revenueTotal));
        s.put("pendingBankTransfers", paymentRepo.findByPaymentStatus(PaymentStatus.PENDING).size());
        s.put("driversTotal", drivers.size());
        s.put("driversAvailable", drivers.stream().filter(d -> "AVAILABLE".equals(d.get("availability"))).count());
        s.put("driversOnline", drivers.stream().filter(d -> Boolean.TRUE.equals(d.get("online"))).count());
        s.put("carsTotal", vehicles.size());
        s.put("carsAvailable", vehicles.stream().filter(v -> "AVAILABLE".equals(v.get("availability"))).count());
        s.put("carsInService", vehicles.stream().filter(v -> "IN_SERVICE".equals(v.get("availability"))).count());
        return s;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    // ============================================================
    // CUSTOMERS
    // ============================================================

    private static String phoneKey(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("\\D", "");
        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }

    /**
     * Customers = CUSTOMER profiles (registered accounts and profiles auto-created
     * from guest bookings) plus older guest bookings without a profile, merged by
     * profile, else email, else phone. "registered" = the customer has a login.
     */
    public List<Map<String, Object>> getCustomers() {

        Map<String, Map<String, Object>> byKey = new LinkedHashMap<>();
        Map<String, String> emailToKey = new HashMap<>();
        Map<String, String> phoneToKey = new HashMap<>();

        for (User u : userRepo.findByRole("CUSTOMER")) {
            Map<String, Object> c = newCustomer();
            c.put("name", u.getName());
            c.put("email", u.getEmail());
            c.put("phone", u.getPhone());
            c.put("registered", u.hasPassword());
            String key = "u:" + u.getId();
            byKey.put(key, c);
            String email = clean(u.getEmail()).toLowerCase(Locale.ROOT);
            if (!email.isEmpty()) emailToKey.putIfAbsent(email, key);
            String phone = phoneKey(u.getPhone());
            if (!phone.isEmpty()) phoneToKey.putIfAbsent(phone, key);
        }

        for (Booking b : bookingRepo.findAll()) {
            String email = clean(b.getCustomerEmail()).toLowerCase(Locale.ROOT);
            String phone = phoneKey(b.getCustomerPhone());

            String key = null;
            if (b.getCustomerUserId() != null && byKey.containsKey("u:" + b.getCustomerUserId())) {
                key = "u:" + b.getCustomerUserId();
            }
            else if (!email.isEmpty() && emailToKey.containsKey(email)) key = emailToKey.get(email);
            else if (!phone.isEmpty() && phoneToKey.containsKey(phone)) key = phoneToKey.get(phone);
            else if (!email.isEmpty()) key = "e:" + email;
            else if (!phone.isEmpty()) key = "p:" + phone;
            else continue;

            Map<String, Object> c = byKey.computeIfAbsent(key, k -> newCustomer());
            if (!email.isEmpty()) emailToKey.putIfAbsent(email, key);
            if (!phone.isEmpty()) phoneToKey.putIfAbsent(phone, key);

            if (c.get("name") == null) c.put("name", b.getCustomerName());
            if (c.get("email") == null && !email.isEmpty()) c.put("email", b.getCustomerEmail());
            if (c.get("phone") == null && !phone.isEmpty()) c.put("phone", b.getCustomerPhone());

            c.put("bookings", (int) c.get("bookings") + 1);
            if ("COMPLETED".equals(b.getStatus()) || "PAID".equals(b.getStatus())) {
                c.put("completedTrips", (int) c.get("completedTrips") + 1);
            }
            if ("CANCELLED".equals(b.getStatus())) {
                c.put("cancelledTrips", (int) c.get("cancelledTrips") + 1);
            }
            if (Boolean.TRUE.equals(b.getPaid())) {
                c.put("totalPaid", round2((double) c.get("totalPaid") + b.getTotalFare()));
            } else if ("COMPLETED".equals(b.getStatus())) {
                c.put("outstanding", round2((double) c.get("outstanding") + b.getTotalFare()));
            }

            LocalDateTime when = b.getBookingTime();
            LocalDateTime last = (LocalDateTime) c.get("lastBooking");
            if (when != null && (last == null || when.isAfter(last))) {
                c.put("lastBooking", when);
                c.put("lastBookingId", b.getId());
            }
        }

        List<Map<String, Object>> list = new ArrayList<>(byKey.values());
        list.sort(Comparator.comparing(
                (Map<String, Object> m) -> (LocalDateTime) m.get("lastBooking"),
                Comparator.nullsLast(Comparator.reverseOrder())));
        return list;
    }

    private static Map<String, Object> newCustomer() {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", null);
        c.put("phone", null);
        c.put("email", null);
        c.put("registered", false);
        c.put("bookings", 0);
        c.put("completedTrips", 0);
        c.put("cancelledTrips", 0);
        c.put("totalPaid", 0.0);
        c.put("outstanding", 0.0);
        c.put("lastBooking", null);
        c.put("lastBookingId", null);
        return c;
    }
}
