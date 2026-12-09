
package com.yrdtaxi.controller;

import com.yrdtaxi.dto.AssignRequest;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.service.AdminService;
import com.yrdtaxi.service.BookingService;
import com.yrdtaxi.service.InvoiceService;
import com.yrdtaxi.service.WhatsAppService;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/bookings")
@CrossOrigin(origins = "http://localhost:3000")
public class BookingController {

    @Autowired
    private WhatsAppService whatsAppService;

    @Autowired
    private BookingService bookingService;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private AdminService adminService;

    // CREATE BOOKING + AUTOMATIC ADMIN WHATSAPP MESSAGE
    @PostMapping
    public Booking createBooking(@RequestBody Booking booking, HttpServletRequest request) {

        // Save booking first, linked to the customer's profile (a logged-in
        // customer's own; a guest's is found by mobile, or created on first booking).
        Booking savedBooking = bookingService.createBookingFor(booking, AuthUser.from(request));

        // Notify admin after successful save
        try {
            whatsAppService.sendAdminBookingMessage(
                    savedBooking.getId(),
                    savedBooking.getCustomerName(),
                    savedBooking.getCustomerPhone(),
                    savedBooking.getPickupLocation(),
                    savedBooking.getDropLocation(),
                    savedBooking.getTripType(),
                    savedBooking.getTotalFare(),
                    Boolean.TRUE.equals(savedBooking.getPaid())
                            ? "PAID"
                            : "PAYMENT PENDING"
            );
        } catch (Exception e) {
            // WhatsApp failure must not undo the saved booking
            System.err.println(
                    "WhatsApp notification failed for booking ID: "
                            + savedBooking.getId()
                            + " - " + e.getMessage()
            );
        }

        return savedBooking;
    }

    // GET ALL BOOKINGS
    @GetMapping
    public List<Booking> getAllBookings() {
        return bookingService.getAllBookings();
    }

    // GET BOOKING BY ID
    @GetMapping("/{id}")
    public Booking getBooking(@PathVariable Long id) {
        return bookingService.getBookingById(id);
    }

    // ACCEPT RIDE
    @PutMapping("/{id}/accept")
    public Booking acceptRide(
            @PathVariable Long id,
            @RequestParam Long driverId) {
        return bookingService.acceptRide(id, driverId);
    }

    // START RIDE
    @PutMapping("/{id}/start")
    public Booking startRide(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.startRide(id, AuthUser.from(request));
    }

    // COMPLETE RIDE
    @PutMapping("/{id}/complete")
    public Booking completeRide(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.completeRide(id, AuthUser.from(request));
    }

    // CANCEL RIDE (customer: not once paid; admin: any trip not yet started)
    @PutMapping("/{id}/cancel")
    public Booking cancelRide(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.cancelRide(id, AuthUser.from(request));
    }

    // ADMIN: assign / change driver + car  { driverId, vehicleId }
    @PutMapping("/{id}/assign")
    public Booking assign(@PathVariable Long id, @RequestBody AssignRequest body) {
        return adminService.assign(id, body.driverId(), body.vehicleId());
    }

    // ADMIN: record that the confirmation was shared with the customer
    @PutMapping("/{id}/confirmation-sent")
    public Booking confirmationSent(@PathVariable Long id) {
        return adminService.markConfirmationSent(id);
    }

    // TEST API
    @GetMapping("/test")
    public String testMethod() {
        return "Booking API working";
    }

    // BOOKINGS BY CUSTOMER PHONE
    // Admin only: a phone number doesn't prove who owns a booking, so a customer
    // could otherwise list other people's bookings by trying numbers.
    @GetMapping("/customer/phone/{phone}")
    public ResponseEntity<?> getBookingsByPhone(
            @PathVariable String phone,
            HttpServletRequest request) {

        AuthUser user = AuthUser.from(request);
        if (user == null || !user.isAdmin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("You can only view your own bookings");
        }

        return ResponseEntity.ok(bookingService.getBookingsByPhone(phone));
    }

    // MY BOOKINGS (logged-in customer): linked to their profile, or made with their
    // account email or their verified mobile. Used by My Bookings and Invoices.
    @GetMapping("/mine")
    public ResponseEntity<?> getMyBookings(HttpServletRequest request) {

        AuthUser user = AuthUser.from(request);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Please log in to continue");
        }

        return ResponseEntity.ok(bookingService.getBookingsForCustomer(user));
    }

    // BOOKINGS BY CUSTOMER EMAIL
    // Customers may only list their own bookings; admins may list anyone's.
    @GetMapping("/customer/email/{email}")
    public ResponseEntity<?> getBookingsByEmail(
            @PathVariable String email,
            HttpServletRequest request) {

        AuthUser user = AuthUser.from(request);

        if (user == null || !user.ownsEmail(email)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("You can only view your own bookings");
        }

        return ResponseEntity.ok(bookingService.getBookingsByEmail(email.trim()));
    }

    // BOOKINGS BY STATUS
    @GetMapping("/status/{status}")
    public List<Booking> getBookingsByStatus(
            @PathVariable String status) {
        return bookingService.getBookingsByStatus(status);
    }

    // TOTAL BOOKINGS
    @GetMapping("/analytics/total")
    public long getTotalBookings() {
        return bookingService.getTotalBookings();
    }

    // BOOKING COUNT BY STATUS
    @GetMapping("/analytics/status/{status}")
    public long getBookingCountByStatus(
            @PathVariable String status) {
        return bookingService.getBookingCountByStatus(status);
    }

    // TOTAL REVENUE
    @GetMapping("/analytics/revenue")
    public double getTotalRevenue() {
        return bookingService.getTotalRevenue();
    }

    // INVOICE
    // Customers only for their own bookings (same email as their account).
    @GetMapping("/{id}/invoice")
    public ResponseEntity<String> getInvoice(
            @PathVariable Long id,
            HttpServletRequest request) {

        Booking booking = bookingService.getBookingById(id);

        AuthUser user = AuthUser.from(request);
        if (user == null || !user.canAccessBooking(booking)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        return ResponseEntity.ok(bookingService.generateInvoice(id));
    }

    // DOWNLOAD INVOICE PDF
    // Customers only for their own bookings (same email as their account).
    @GetMapping("/{id}/invoice/pdf")
    public ResponseEntity<byte[]> getInvoicePdf(
            @PathVariable Long id,
            HttpServletRequest request) {

        Booking booking = bookingService.getBookingById(id);

        AuthUser user = AuthUser.from(request);
        if (user == null || !user.canAccessBooking(booking)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        byte[] pdf = invoiceService.generateInvoicePdf(booking);

        return ResponseEntity.ok()
                .header(
                        "Content-Disposition",
                        "attachment; filename=invoice-" + id + ".pdf"
                )
                .header("Content-Type", "application/pdf")
                .body(pdf);
    }

    // DRIVER ACTIONS: caller must be the assigned driver (or admin) and the
    // booking must be in the right status, else 403 / 409 with {message}.

    // DRIVER ACCEPT (DRIVER_ASSIGNED -> ACCEPTED)
    @PutMapping("/{id}/driver-accept")
    public Booking driverAccept(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.driverAcceptBooking(id, AuthUser.from(request));
    }

    // DRIVER REJECT (DRIVER_ASSIGNED -> REQUESTED, driver removed)
    @PutMapping("/{id}/driver-reject")
    public Booking driverReject(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.driverRejectBooking(id, AuthUser.from(request));
    }

    // VERIFY RIDE OTP (only when DRIVER_REACHED)
    @PutMapping("/{id}/verify-otp")
    public Booking verifyRideOtp(
            @PathVariable Long id,
            @RequestParam String otp,
            HttpServletRequest request) {
        return bookingService.verifyRideOtp(id, otp, AuthUser.from(request));
    }

    // DRIVER REACHED (ACCEPTED -> DRIVER_REACHED)
    @PutMapping("/{id}/driver-reached")
    public Booking driverReached(@PathVariable Long id, HttpServletRequest request) {
        return bookingService.driverReached(id, AuthUser.from(request));
    }
}







