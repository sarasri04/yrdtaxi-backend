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
import org.springframework.transaction.annotation.Transactional;

/**
 * Adding a mobile number to an account that has none (accounts registered by
 * email before mobiles were required). The number is proven with an SMS code.
 * If a guest profile already exists for that number (made by earlier bookings),
 * its bookings move into the account and the empty guest profile is removed.
 */
@Service
public class AccountService {

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private BookingRepository bookingRepo;

    @Autowired
    private OtpService otpService;

    /** Step 1: checks the number can be added, then sends the code. */
    public void sendAddPhoneCode(AuthUser caller, String rawPhone) {
        User user = accountWithoutPhone(caller);
        String phone = validPhone(rawPhone);
        guestProfileOrNull(user, phone); // throws if another account owns it
        otpService.send(phone);
    }

    /** Step 2: verifies the code and saves the number. Returns the updated account. */
    @Transactional
    public User addPhone(AuthUser caller, String rawPhone, String code) {
        User user = accountWithoutPhone(caller);
        String phone = validPhone(rawPhone);
        User guest = guestProfileOrNull(user, phone);

        otpService.verify(phone, code);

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

    private User accountWithoutPhone(AuthUser caller) {
        if (caller == null || caller.id() == null) {
            throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
                    "Please log in to continue");
        }

        User user = userRepo.findById(caller.id())
                .orElseThrow(() -> ApiException.notFound("Account not found"));

        if (user.getPhone() != null && !user.getPhone().isBlank()) {
            throw ApiException.conflict("Your account already has the mobile number "
                    + user.getPhone() + ".");
        }
        return user;
    }

    private static String validPhone(String raw) {
        String phone = PhoneNumbers.normalize(raw);
        if (phone == null) {
            throw ApiException.badRequest("Please enter a valid 10-digit mobile number.");
        }
        return phone;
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
