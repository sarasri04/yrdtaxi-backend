package com.yrdtaxi.service;

import com.yrdtaxi.dto.DriverRequest;
import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;
import com.yrdtaxi.model.User;
import com.yrdtaxi.model.Vehicle;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.DriverRepository;
import com.yrdtaxi.repository.PaymentRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.repository.VehicleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Fleet availability, driver+car assignment and customers (no DB). */
class AdminServiceTest {

    private BookingRepository bookingRepo;
    private DriverRepository driverRepo;
    private VehicleRepository vehicleRepo;
    private UserRepository userRepo;
    private AdminService service;

    private final List<Booking> bookings = new ArrayList<>();
    private Driver ravi;
    private Driver kumar;
    private Vehicle swift;
    private Vehicle suv;

    @BeforeEach
    void setUp() {
        bookingRepo = mock(BookingRepository.class);
        driverRepo = mock(DriverRepository.class);
        vehicleRepo = mock(VehicleRepository.class);
        userRepo = mock(UserRepository.class);
        PaymentRepository paymentRepo = mock(PaymentRepository.class);

        service = new AdminService();
        ReflectionTestUtils.setField(service, "bookingRepo", bookingRepo);
        ReflectionTestUtils.setField(service, "driverRepo", driverRepo);
        ReflectionTestUtils.setField(service, "vehicleRepo", vehicleRepo);
        ReflectionTestUtils.setField(service, "userRepo", userRepo);
        ReflectionTestUtils.setField(service, "paymentRepo", paymentRepo);

        ravi = driver(1L, "Ravi");
        kumar = driver(2L, "Kumar");
        swift = vehicle(11L, "TN48AB1234", "SWIFT", "ACTIVE");
        suv = vehicle(12L, "TN48CD5678", "SUV", "ACTIVE");

        when(driverRepo.findAll()).thenReturn(List.of(ravi, kumar));
        when(vehicleRepo.findAll()).thenReturn(List.of(swift, suv));
        when(driverRepo.findById(1L)).thenReturn(Optional.of(ravi));
        when(driverRepo.findById(2L)).thenReturn(Optional.of(kumar));
        when(vehicleRepo.findById(11L)).thenReturn(Optional.of(swift));
        when(vehicleRepo.findById(12L)).thenReturn(Optional.of(suv));
        when(bookingRepo.findAll()).thenReturn(bookings);
        when(bookingRepo.findByStatusIn(any())).thenAnswer(i -> {
            java.util.Collection<?> statuses = i.getArgument(0);
            return bookings.stream().filter(b -> statuses.contains(b.getStatus())).toList();
        });
        when(bookingRepo.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));
        when(driverRepo.save(any(Driver.class))).thenAnswer(i -> i.getArgument(0));
        when(vehicleRepo.save(any(Vehicle.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static Driver driver(Long id, String name) {
        Driver d = new Driver();
        d.setId(id);
        d.setName(name);
        d.setPhone("9876543210");
        d.setAvailable(true);
        return d;
    }

    private static Vehicle vehicle(Long id, String number, String type, String status) {
        Vehicle v = new Vehicle();
        v.setId(id);
        v.setVehicleNumber(number);
        v.setCabType(type);
        v.setVehicleStatus(status);
        return v;
    }

    private Booking booking(Long id, String status) {
        Booking b = new Booking();
        b.setId(id);
        b.setStatus(status);
        b.setCabType("SWIFT");
        b.setBookingTime(LocalDateTime.now());
        bookings.add(b);
        when(bookingRepo.findById(id)).thenReturn(Optional.of(b));
        return b;
    }

    private static HttpStatus statusOf(Runnable r) {
        return assertThrows(ApiException.class, r::run).getStatus();
    }

    @Test
    void assignSetsDriverCarAndStatus() {
        Booking b = booking(100L, "REQUESTED");

        service.assign(100L, 1L, 11L);

        assertSame(ravi, b.getDriver());
        assertSame(swift, b.getVehicle());
        assertEquals("DRIVER_ASSIGNED", b.getStatus());
        assertFalse(ravi.isAvailable());
        assertNull(b.getConfirmationSentAt());
    }

    @Test
    void busyDriverOrCarCannotBeAssignedTwice() {
        Booking first = booking(100L, "ACCEPTED");
        first.setDriver(ravi);
        first.setVehicle(swift);
        booking(101L, "REQUESTED");

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.assign(101L, 1L, 12L)));
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.assign(101L, 2L, 11L)));
        service.assign(101L, 2L, 12L); // both free
    }

    @Test
    void carInServiceCannotBeAssigned() {
        suv.setVehicleStatus("SERVICE");
        booking(100L, "REQUESTED");

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.assign(100L, 1L, 12L)));
    }

    @Test
    void cannotReassignAfterDriverReachedOrTripStarted() {
        booking(100L, "STARTED");
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.assign(100L, 1L, 11L)));

        booking(101L, "DRIVER_REACHED");
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.assign(101L, 1L, 11L)));
    }

    @Test
    void changingDriverFreesOldDriverAndNeedsNewConfirmation() {
        Booking b = booking(100L, "ACCEPTED");
        b.setDriver(ravi);
        b.setVehicle(swift);
        b.setConfirmationSentAt(LocalDateTime.now());
        ravi.setAvailable(false);

        service.assign(100L, 2L, 11L);

        assertSame(kumar, b.getDriver());
        assertTrue(ravi.isAvailable());
        assertEquals("DRIVER_ASSIGNED", b.getStatus());
        assertNull(b.getConfirmationSentAt());
    }

    @Test
    void changingOnlyCarKeepsAcceptedStatus() {
        Booking b = booking(100L, "ACCEPTED");
        b.setDriver(ravi);
        b.setVehicle(swift);

        service.assign(100L, 1L, 12L);

        assertEquals("ACCEPTED", b.getStatus());
        assertSame(suv, b.getVehicle());
    }

    @Test
    void fleetShowsAvailability() {
        Booking b = booking(100L, "STARTED");
        b.setDriver(ravi);
        b.setVehicle(swift);
        suv.setVehicleStatus("SERVICE");

        Map<String, Object> fleet = service.getFleet();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> drivers = (List<Map<String, Object>>) fleet.get("drivers");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cars = (List<Map<String, Object>>) fleet.get("vehicles");

        Map<String, Object> raviRow = drivers.stream().filter(d -> d.get("id").equals(1L)).findFirst().orElseThrow();
        Map<String, Object> kumarRow = drivers.stream().filter(d -> d.get("id").equals(2L)).findFirst().orElseThrow();
        assertEquals("ON_TRIP", raviRow.get("availability"));
        assertEquals(100L, raviRow.get("currentBookingId"));
        assertEquals("AVAILABLE", kumarRow.get("availability"));

        Map<String, Object> swiftRow = cars.stream().filter(v -> v.get("id").equals(11L)).findFirst().orElseThrow();
        Map<String, Object> suvRow = cars.stream().filter(v -> v.get("id").equals(12L)).findFirst().orElseThrow();
        assertEquals("ON_TRIP", swiftRow.get("availability"));
        assertEquals("IN_SERVICE", suvRow.get("availability"));
    }

    @Test
    void driverAccountLinkMustBeAnUnlinkedDriverLogin() {
        User customer = new User();
        customer.setId(50L);
        customer.setRole("CUSTOMER");
        when(userRepo.findByEmail("cust@example.com")).thenReturn(customer);

        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.createDriver(
                new DriverRequest("Mani", "9876543210", "", "cust@example.com"))));
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.createDriver(
                new DriverRequest("Mani", "9876543210", "", "nobody@example.com"))));

        User driverUser = new User();
        driverUser.setId(60L);
        driverUser.setRole("DRIVER");
        when(userRepo.findByEmail("mani@example.com")).thenReturn(driverUser);
        when(driverRepo.findByUserId(60L)).thenReturn(Optional.empty());

        Driver created = service.createDriver(new DriverRequest("Mani", "98765 43210", "TN-123", "mani@example.com"));
        assertEquals(60L, created.getUserId());
        assertEquals("TN-123", created.getLicenseNumber());
    }

    @Test
    void invalidDriverPhoneIsRejected() {
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.createDriver(
                new DriverRequest("Mani", "123", "", ""))));
    }

    @Test
    void vehicleValidation() {
        Vehicle bad = vehicle(null, "TN 01 X 1", "BUS", "ACTIVE");
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(() -> service.createVehicle(bad)));

        Vehicle dup = vehicle(null, "tn48 ab1234", "SWIFT", null);
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> service.createVehicle(dup)));

        Vehicle ok = service.createVehicle(vehicle(null, "tn 45 zz 9999", "ertiga", null));
        assertEquals("TN45ZZ9999", ok.getVehicleNumber());
        assertEquals("ERTIGA", ok.getCabType());
        assertEquals("ACTIVE", ok.getVehicleStatus());
    }

    @Test
    void autoCreatedProfileIsListedOnceAsGuestWithItsBookings() {
        User p = new User();
        p.setId(5L);
        p.setName("Kumar");
        p.setPhone("9123456789");
        p.setRole("CUSTOMER"); // no email, no password
        when(userRepo.findByRole("CUSTOMER")).thenReturn(List.of(p));

        Booking a = booking(1L, "COMPLETED");
        a.setCustomerUserId(5L);
        a.setCustomerPhone("9123456789");
        Booking old = booking(2L, "CANCELLED"); // before profiles: matched by mobile
        old.setCustomerPhone("+91 91234 56789");

        List<Map<String, Object>> customers = service.getCustomers();

        assertEquals(1, customers.size());
        assertEquals(false, customers.get(0).get("registered"));
        assertEquals(2, customers.get(0).get("bookings"));
    }

    @Test
    void customersMergeAccountsAndGuestBookings() {
        User u = new User();
        u.setName("Priya");
        u.setId(1L);
        u.setEmail("priya@example.com");
        u.setPassword("hash"); // has a login
        u.setRole("CUSTOMER");
        when(userRepo.findByRole("CUSTOMER")).thenReturn(List.of(u));

        Booking a = booking(1L, "PAID");
        a.setCustomerEmail("PRIYA@example.com");
        a.setCustomerPhone("+91 98765 43210");
        a.setPaid(true);
        a.setTotalFare(2000);

        Booking b = booking(2L, "COMPLETED");
        b.setCustomerPhone("9876543210"); // same phone, no email
        b.setTotalFare(1500);

        Booking guest = booking(3L, "CANCELLED");
        guest.setCustomerName("Guest");
        guest.setCustomerPhone("9000000000");

        List<Map<String, Object>> customers = service.getCustomers();

        assertEquals(2, customers.size());
        Map<String, Object> priya = customers.stream()
                .filter(c -> "Priya".equals(c.get("name"))).findFirst().orElseThrow();
        assertEquals(true, priya.get("registered"));
        assertEquals(2, priya.get("bookings"));
        assertEquals(2000.0, priya.get("totalPaid"));
        assertEquals(1500.0, priya.get("outstanding"));
    }
}
