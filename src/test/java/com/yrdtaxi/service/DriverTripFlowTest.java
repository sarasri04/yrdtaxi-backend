package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.DriverRepository;
import com.yrdtaxi.security.AccessRules;
import com.yrdtaxi.security.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Driver ownership, trip status guards and driver earnings (no DB). */
class DriverTripFlowTest {

    private final AuthUser driverUser = new AuthUser(10L, "d@example.com", "Ravi", "DRIVER");
    private final AuthUser otherDriverUser = new AuthUser(11L, "o@example.com", "Other", "DRIVER");
    private final AuthUser admin = new AuthUser(1L, "a@example.com", "Admin", "ADMIN");

    private DriverRepository driverRepo;
    private BookingRepository bookingRepo;
    private DriverService driverService;
    private BookingService bookingService;
    private Driver driver;

    @BeforeEach
    void setUp() {
        driverRepo = mock(DriverRepository.class);
        bookingRepo = mock(BookingRepository.class);
        when(driverRepo.save(any(Driver.class))).thenAnswer(i -> i.getArgument(0));
        when(bookingRepo.save(any(Booking.class))).thenAnswer(i -> i.getArgument(0));

        driverService = new DriverService();
        ReflectionTestUtils.setField(driverService, "driverRepo", driverRepo);
        ReflectionTestUtils.setField(driverService, "bookingRepo", bookingRepo);

        bookingService = new BookingService();
        ReflectionTestUtils.setField(bookingService, "bookingRepo", bookingRepo);
        ReflectionTestUtils.setField(bookingService, "driverRepository", driverRepo);
        ReflectionTestUtils.setField(bookingService, "driverService", driverService);

        driver = new Driver();
        driver.setId(5L);
        driver.setUserId(driverUser.id());
    }

    private Booking booking(String status) {
        Booking b = new Booking();
        b.setId(100L);
        b.setStatus(status);
        b.setDriver(driver);
        b.setRideOtp("1234");
        when(bookingRepo.findById(100L)).thenReturn(Optional.of(b));
        return b;
    }

    private static HttpStatus statusOf(Runnable r) {
        ApiException e = assertThrows(ApiException.class, r::run);
        return e.getStatus();
    }

    // ---------- /me ----------

    @Test
    void meCreatesDriverRecordOnFirstCall() {
        when(driverRepo.findByUserId(10L)).thenReturn(Optional.empty());

        Driver me = driverService.getOrCreateForUser(driverUser);

        assertEquals(10L, me.getUserId());
        assertEquals("Ravi", me.getName());
        assertTrue(me.isAvailable());
        assertFalse(me.getOnline());
        verify(driverRepo).save(any(Driver.class));
    }

    @Test
    void meReturnsExistingDriverRecord() {
        when(driverRepo.findByUserId(10L)).thenReturn(Optional.of(driver));

        assertSame(driver, driverService.getOrCreateForUser(driverUser));
        verify(driverRepo, never()).save(any());
    }

    @Test
    void meIsNotFoundForNonDrivers() {
        assertEquals(HttpStatus.NOT_FOUND, statusOf(() -> driverService.getOrCreateForUser(admin)));
    }

    @Test
    void meIsADriverOnlyRoute() {
        assertEquals(Set.of("DRIVER", "ADMIN"), AccessRules.rolesFor("GET", "/api/drivers/me"));
    }

    @Test
    void customerProfileRoutes() {
        assertEquals(Set.of("CUSTOMER", "ADMIN"), AccessRules.rolesFor("GET", "/api/bookings/mine"));
        assertEquals(Set.of("ADMIN"), AccessRules.rolesFor("GET", "/api/bookings/5"));
        assertTrue(AccessRules.rolesFor("GET", "/api/customers/lookup").isEmpty());
        assertTrue(AccessRules.rolesFor("POST", "/api/auth/register/send-otp").isEmpty());
    }

    @Test
    void customerSeesBookingsLinkedToProfileOrVerifiedMobile() {
        AuthUser cust = new AuthUser(20L, null, "Cust", "CUSTOMER", "9876543210");
        Booking linked = new Booking();
        linked.setCustomerUserId(20L);
        Booking byMobile = new Booking();
        byMobile.setCustomerPhone("+91 98765 43210");
        Booking other = new Booking();
        other.setCustomerPhone("9000000000");
        other.setCustomerUserId(21L);

        assertTrue(cust.canAccessBooking(linked));
        assertTrue(cust.canAccessBooking(byMobile));
        assertFalse(cust.canAccessBooking(other));
    }

    // ---------- ownership ----------

    @Test
    void driverCannotUseAnotherDriversId() {
        when(driverRepo.findById(5L)).thenReturn(Optional.of(driver));

        assertSame(driver, driverService.getOwnedDriver(5L, driverUser));
        assertSame(driver, driverService.getOwnedDriver(5L, admin));
        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> driverService.getOwnedDriver(5L, otherDriverUser)));
    }

    @Test
    void driverCannotActOnAnotherDriversTrip() {
        booking("DRIVER_ASSIGNED");

        assertEquals(HttpStatus.FORBIDDEN,
                statusOf(() -> bookingService.driverAcceptBooking(100L, otherDriverUser)));
    }

    @Test
    void driverCannotActOnUnassignedTrip() {
        booking("REQUESTED").setDriver(null);

        assertEquals(HttpStatus.FORBIDDEN,
                statusOf(() -> bookingService.driverAcceptBooking(100L, driverUser)));
    }

    // ---------- status guards ----------

    @Test
    void fullTripFlowInOrder() {
        Booking b = booking("DRIVER_ASSIGNED");

        bookingService.driverAcceptBooking(100L, driverUser);
        assertEquals("ACCEPTED", b.getStatus());

        bookingService.driverReached(100L, driverUser);
        assertEquals("DRIVER_REACHED", b.getStatus());

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.startRide(100L, driverUser)));

        assertEquals(HttpStatus.BAD_REQUEST,
                statusOf(() -> bookingService.verifyRideOtp(100L, "9999", driverUser)));
        bookingService.verifyRideOtp(100L, " 1234 ", driverUser);
        assertTrue(b.getOtpVerified());

        bookingService.startRide(100L, driverUser);
        assertEquals("STARTED", b.getStatus());

        bookingService.completeRide(100L, driverUser);
        assertEquals("COMPLETED", b.getStatus());
        assertNotNull(b.getEndTime());
    }

    @Test
    void stepsOutOfOrderAreRejected() {
        booking("CANCELLED");
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.driverAcceptBooking(100L, driverUser)));

        booking("DRIVER_ASSIGNED");
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.driverReached(100L, driverUser)));
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.completeRide(100L, driverUser)));

        booking("ACCEPTED");
        assertEquals(HttpStatus.CONFLICT,
                statusOf(() -> bookingService.verifyRideOtp(100L, "1234", driverUser)));
        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.driverRejectBooking(100L, driverUser)));
    }

    @Test
    void prepaidTripEndsAsPaid() {
        Booking b = booking("STARTED");
        b.setOtpVerified(true);
        b.setPaid(true);

        bookingService.completeRide(100L, driverUser);

        assertEquals("PAID", b.getStatus());
    }

    @Test
    void paidBookingCannotBeCancelled() {
        Booking b = booking("DRIVER_ASSIGNED");
        b.setCustomerEmail("c@example.com");
        b.setPaid(true);

        assertEquals(HttpStatus.CONFLICT, statusOf(() -> bookingService.cancelRide(100L, new AuthUser(20L, "c@example.com", "Cust", "CUSTOMER"))));
    }

    @Test
    void customerCannotCancelSomeoneElsesBooking() {
        Booking b = booking("REQUESTED");
        b.setCustomerEmail("someone@example.com");

        assertEquals(HttpStatus.FORBIDDEN, statusOf(() -> bookingService.cancelRide(100L, new AuthUser(20L, "c@example.com", "Cust", "CUSTOMER"))));
        assertEquals("REQUESTED", b.getStatus());
    }

    @Test
    void customerCanAccessOnlyOwnBookings() {
        AuthUser cust = new AuthUser(20L, "c@example.com", "Cust", "CUSTOMER");
        assertTrue(cust.ownsEmail(" C@Example.com "));
        assertFalse(cust.ownsEmail("someone@example.com"));
        assertFalse(cust.ownsEmail(null));
        assertTrue(admin.ownsEmail("someone@example.com"));
    }

    // ---------- earnings ----------

    private static Booking trip(String status, double total, double tolls, double km, LocalDateTime end) {
        Booking b = new Booking();
        b.setStatus(status);
        b.setTotalFare(total);
        b.setTollFees(tolls);
        b.setDistance(km);
        b.setEndTime(end);
        return b;
    }

    @Test
    void earningsExcludeTollsAndCountPaidFinishedTrips() {
        LocalDateTime now = LocalDateTime.now();
        when(bookingRepo.findByDriver(driver)).thenReturn(List.of(
                trip("COMPLETED", 2000, 200, 110, now),                // 1800 today
                trip("PAID", 3000, 0, 150, now.minusDays(3)),          // 3000 earlier
                trip("PAID", 5000, 0, 300, null),                      // prepaid, never run: excluded
                trip("STARTED", 4000, 0, 200, null),                   // in progress: excluded
                trip("CANCELLED", 1000, 0, 50, null)));                // excluded

        Map<String, Object> e = driverService.getDriverEarnings(driver);

        assertEquals(4800.0, e.get("totalEarnings"));
        assertEquals(1800.0, e.get("todayEarnings"));
        assertEquals(2, e.get("completedTrips"));
        assertEquals(1, e.get("todayTrips"));
        assertEquals(260.0, e.get("totalKm"));
    }
}
