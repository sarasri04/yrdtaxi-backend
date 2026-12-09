package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.util.PhoneNumbers;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One customer profile (users row, role CUSTOMER) per mobile number.
 *
 * - A guest's first booking creates a profile without password (it can't log in).
 * - Later bookings with the same mobile reuse it: never a second profile for the
 *   same mobile or email.
 * - Registering with that mobile (OTP-verified) takes the profile over, with its
 *   booking history (see AuthController).
 */
@Service
public class CustomerProfileService {

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private BookingRepository bookingRepo;

    /**
     * Details to pre-fill the booking form for someone who typed this mobile.
     * Public, so only the name and a masked email are returned.
     */
    public Map<String, Object> lookup(String rawPhone) {
        String phone = PhoneNumbers.normalize(rawPhone);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", false);

        if (phone == null) return result;

        String name = null;
        String email = null;

        User user = userRepo.findByPhone(phone);
        if (user != null && "CUSTOMER".equals(user.getRole())) {
            name = user.getName();
            email = user.getEmail();
        } else if (user == null) {
            // Customers who booked before profiles existed: use their latest booking.
            Booking last = latestBookingFor(phone);
            if (last != null) {
                name = last.getCustomerName();
                email = last.getCustomerEmail();
            }
        }

        if (name == null && email == null) return result;

        result.put("found", true);
        result.put("name", name);
        result.put("maskedEmail", PhoneNumbers.maskEmail(email));
        return result;
    }

    /**
     * Fills in who the booking belongs to (before it is saved):
     * normalizes the mobile, links the booking to the customer's profile, creating
     * the profile on a guest's first booking. A blank email is filled from the
     * profile (the booking form shows it masked).
     */
    public void attachCustomer(Booking booking, AuthUser caller) {
        String phone = PhoneNumbers.normalize(booking.getCustomerPhone());
        if (phone == null) {
            throw ApiException.badRequest("Please enter a valid 10-digit mobile number.");
        }
        booking.setCustomerPhone(phone);

        String email = clean(booking.getCustomerEmail());
        booking.setCustomerEmail(email.isEmpty() ? null : email);
        booking.setCustomerUserId(null); // never trust a value sent by the client

        // Logged-in customer: the booking is theirs (they may book for someone
        // else's mobile, so no profile is created or changed for that number).
        if (caller != null && "CUSTOMER".equals(caller.role()) && caller.id() != null) {
            booking.setCustomerUserId(caller.id());
            if (caller.email() != null && !caller.email().isBlank()) {
                booking.setCustomerEmail(caller.email().trim());
            }
            return;
        }

        User byPhone = userRepo.findByPhone(phone);
        User byEmail = email.isEmpty() ? null : firstByEmail(email);

        // A driver/admin account owning this mobile or email is never used as (or
        // copied into) a customer profile.
        boolean emailUsedByStaff = byEmail != null && !"CUSTOMER".equals(byEmail.getRole());
        if (emailUsedByStaff) byEmail = null;
        if (byPhone != null && !"CUSTOMER".equals(byPhone.getRole())) {
            // Can't create a second profile with the same (unique) mobile either:
            // keep the booking unlinked, as before profiles existed.
            booking.setCustomerEmail(email.isEmpty() ? null : email);
            return;
        }

        if (byPhone != null && byEmail != null && !byPhone.getId().equals(byEmail.getId())) {
            throw ApiException.conflict(
                    "This email is already registered with another mobile number. "
                            + "Please use that mobile number, or a different email.");
        }

        if (byPhone == null && byEmail != null && byEmail.getPhone() != null) {
            throw ApiException.conflict(
                    "This email is already registered with another mobile number. "
                            + "Please use that mobile number, or a different email.");
        }

        User profile = byPhone != null ? byPhone : byEmail;

        if (profile == null) {
            // Guest's first booking: create their profile (no password).
            profile = new User();
            profile.setName(clean(booking.getCustomerName()));
            profile.setPhone(phone);
            profile.setRole("CUSTOMER");
            profile.setEmail(email.isEmpty() ? emailFromOldBookings(phone)
                    : emailUsedByStaff ? null : email);
            profile = userRepo.save(profile);
        } else if (!profile.hasPassword()) {
            // Fill gaps on an auto-created profile. A registered account's mobile
            // is only ever set by OTP, never by a booking.
            boolean changed = false;
            if (profile.getPhone() == null) {
                profile.setPhone(phone);
                changed = true;
            }
            if ((profile.getEmail() == null || profile.getEmail().isBlank())
                    && !email.isEmpty() && !emailUsedByStaff) {
                profile.setEmail(email);
                changed = true;
            }
            if (changed) profile = userRepo.save(profile);
        }

        booking.setCustomerUserId(profile.getId());

        if (booking.getCustomerEmail() == null && profile.getEmail() != null) {
            booking.setCustomerEmail(profile.getEmail());
        }
    }

    private String emailFromOldBookings(String phone) {
        Booking last = latestBookingFor(phone);
        if (last == null) return null;
        String email = clean(last.getCustomerEmail());
        // Only if no other profile has that email already.
        return email.isEmpty() || firstByEmail(email) != null ? null : email;
    }

    private Booking latestBookingFor(String phone) {
        List<Booking> list = bookingRepo.findByCustomerPhoneIn(PhoneNumbers.storedVariants(phone));
        return list.stream()
                .max(Comparator.comparing(Booking::getId))
                .orElse(null);
    }

    private User firstByEmail(String email) {
        List<User> users = userRepo.findAllByEmailIgnoreCase(email);
        return users.isEmpty() ? null : users.get(0);
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}
