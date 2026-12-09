package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.util.PhoneNumbers;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adding or changing the account's mobile number. The new number is proven with an
 * SMS code; changing an existing number also needs the current password (so a
 * device left logged in isn't enough to move the account to another number).
 * If a guest profile already exists for the new number (made by earlier bookings),
 * its bookings move into the account and the empty guest profile is removed.
 * When changing, bookings made with the old number before profiles existed are
 * linked to the account first, so the customer's history stays in My Bookings.
 */
@Service
public class AccountService {

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private BookingRepository bookingRepo;

    @Autowired
    private OtpService otpService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /** Step 1: checks the number can be used (and the password, when changing), then sends the code. */
    public void sendPhoneCode(AuthUser caller, String rawPhone, String currentPassword) {
        User user = account(caller);
        String phone = newPhone(user, rawPhone);
        checkPasswordIfChanging(user, currentPassword);
        guestProfileOrNull(user, phone); // throws if another account owns it
        otpService.send(phone);
    }

    /** Step 2: verifies the code and saves the number. Returns the updated account. */
    @Transactional
    public User savePhone(AuthUser caller, String rawPhone, String code, String currentPassword) {
        User user = account(caller);
        String phone = newPhone(user, rawPhone);
        checkPasswordIfChanging(user, currentPassword);
        User guest = guestProfileOrNull(user, phone);

        otpService.verify(phone, code);

        String oldPhone = user.getPhone();
        if (hasPhone(user)) {
            // Old bookings found only through the old number: keep them in this account.
            List<Booking> legacy = bookingRepo.findByCustomerPhoneIn(PhoneNumbers.storedVariants(oldPhone))
                    .stream()
                    .filter(b -> b.getCustomerUserId() == null)
                    .toList();
            legacy.forEach(b -> b.setCustomerUserId(user.getId()));
            bookingRepo.saveAll(legacy);
        }

        if (guest != null) {
            java.util.List<Booking> moved = bookingRepo.findByCustomerUserId(guest.getId());
            for (Booking b : moved) {
                b.setCustomerUserId(user.getId());
            }
            bookingRepo.saveAll(moved);
            userRepo.delete(guest);
            userRepo.flush(); // frees the (unique) mobile before it is set below
        }

        user.setPhone(phone);
        return userRepo.save(user);
    }

    private User account(AuthUser caller) {
        if (caller == null || caller.id() == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Please log in to continue");
        }

        return userRepo.findById(caller.id())
                .orElseThrow(() -> ApiException.notFound("Account not found"));
    }

    private static boolean hasPhone(User user) {
        return user.getPhone() != null && !user.getPhone().isBlank();
    }

    private static String newPhone(User user, String raw) {
        String phone = PhoneNumbers.normalize(raw);
        if (phone == null) {
            throw ApiException.badRequest("Please enter a valid 10-digit mobile number.");
        }
        if (phone.equals(user.getPhone())) {
            throw ApiException.badRequest("This is already your mobile number.");
        }
        return phone;
    }

    private void checkPasswordIfChanging(User user, String currentPassword) {
        if (!hasPhone(user)) return; // first mobile on an email-only account

        String stored = user.getPassword();
        if (currentPassword == null || currentPassword.isEmpty() || stored == null
                || !passwordEncoder.matches(currentPassword, stored)) {
            throw ApiException.forbidden("Your current password is not correct.");
        }
    }

    /**
     * The guest profile that already has this mobile (to merge), or null if the
     * mobile is free. Another real account, or a driver/admin, owning it → 409.
     */
    private User guestProfileOrNull(User account, String phone) {
        User owner = userRepo.findByPhone(phone);

        if (owner == null || owner.getId().equals(account.getId())) {
            return null;
        }

        if (owner.hasPassword() || !"CUSTOMER".equals(owner.getRole())
                || !"CUSTOMER".equals(account.getRole())) {
            throw ApiException.conflict(
                    "This mobile number belongs to another account. Please call YRD TAXI support.");
        }

        return owner;
    }
}
