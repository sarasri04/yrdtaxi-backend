package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AccessRules;
import com.yrdtaxi.security.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Adding a verified mobile to an old email-only account (no DB). */
class AccountServiceTest {

    private UserRepository userRepo;
    private BookingRepository bookingRepo;
    private OtpService otpService;
    private AccountService service;

    private User account;
    private final AuthUser caller = new AuthUser(1L, "old@example.com", "Old", "CUSTOMER");

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        bookingRepo = mock(BookingRepository.class);
        otpService = mock(OtpService.class);

        service = new AccountService();
        ReflectionTestUtils.setField(service, "userRepo", userRepo);
        ReflectionTestUtils.setField(service, "bookingRepo", bookingRepo);
        ReflectionTestUtils.setField(service, "otpService", otpService);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        ReflectionTestUtils.setField(service, "passwordEncoder", encoder);

        account = user(1L, null, "old@example.com", encoder.encode("secret123"));
        when(userRepo.findById(1L)).thenReturn(Optional.of(account));
        when(userRepo.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static User user(long id, String phone, String email, String password) {
        User u = new User();
        u.setId(id);
        u.setPhone(phone);
        u.setEmail(email);
        u.setPassword(password);
        u.setRole("CUSTOMER");
        return u;
    }

    @Test
    void addsVerifiedMobile() {
        User saved = service.savePhone(caller, "+91 98765 43210", "123456", null);

        verify(otpService).verify("9876543210", "123456");
        assertEquals("9876543210", saved.getPhone());
        verify(userRepo, never()).delete(any());
    }

    @Test
    void wrongCodeSavesNothing() {
        doThrow(ApiException.badRequest("Wrong verification code.")).when(otpService).verify(any(), any());

        assertThrows(ApiException.class, () -> service.savePhone(caller, "9876543210", "000000", null));
        assertNull(account.getPhone());
        verify(userRepo, never()).save(any());
    }

    @Test
    void guestProfileBookingsMoveIntoTheAccount() {
        User guest = user(7L, "9876543210", null, null);
        when(userRepo.findByPhone("9876543210")).thenReturn(guest);
        Booking b1 = new Booking();
        b1.setCustomerUserId(7L);
        Booking b2 = new Booking();
        b2.setCustomerUserId(7L);
        when(bookingRepo.findByCustomerUserId(7L)).thenReturn(List.of(b1, b2));

        service.savePhone(caller, "9876543210", "123456", null);

        assertEquals(1L, b1.getCustomerUserId());
        assertEquals(1L, b2.getCustomerUserId());
        verify(bookingRepo).saveAll(List.of(b1, b2));
        verify(userRepo).delete(guest);
        assertEquals("9876543210", account.getPhone());
    }

    @Test
    void mobileOfAnotherRealAccountIsRefusedBeforeSendingACode() {
        when(userRepo.findByPhone("9876543210")).thenReturn(user(8L, "9876543210", "x@example.com", "hash"));

        ApiException e = assertThrows(ApiException.class,
                () -> service.sendPhoneCode(caller, "9876543210", null));
        assertEquals(409, e.getStatus().value());
        verify(otpService, never()).send(any());
    }

    // ---------- changing an existing mobile ----------

    @Test
    void changingNeedsTheCurrentPasswordBeforeAnySms() {
        account.setPhone("9000000000");

        assertEquals(403, assertThrows(ApiException.class,
                () -> service.sendPhoneCode(caller, "9876543210", null)).getStatus().value());
        assertEquals(403, assertThrows(ApiException.class,
                () -> service.sendPhoneCode(caller, "9876543210", "wrong")).getStatus().value());
        verify(otpService, never()).send(any());

        service.sendPhoneCode(caller, "9876543210", "secret123");
        verify(otpService).send("9876543210");
    }

    @Test
    void changeSavesNewMobileAndKeepsOldNumbersBookings() {
        account.setPhone("9000000000");
        Booking legacy = new Booking(); // made with the old number before profiles existed
        legacy.setCustomerPhone("+91 90000 00000");
        Booking someoneElses = new Booking(); // same old number, but linked to another profile
        someoneElses.setCustomerUserId(42L);
        when(bookingRepo.findByCustomerPhoneIn(any())).thenReturn(List.of(legacy, someoneElses));

        User saved = service.savePhone(caller, "9876543210", "123456", "secret123");

        assertEquals("9876543210", saved.getPhone());
        assertEquals(1L, legacy.getCustomerUserId());
        assertEquals(42L, someoneElses.getCustomerUserId());
        verify(bookingRepo).saveAll(List.of(legacy));
    }

    @Test
    void changeWithWrongPasswordSavesNothing() {
        account.setPhone("9000000000");

        assertThrows(ApiException.class,
                () -> service.savePhone(caller, "9876543210", "123456", "wrong"));
        assertEquals("9000000000", account.getPhone());
        verify(otpService, never()).verify(any(), any());
    }

    @Test
    void sameNumberIsRefused() {
        account.setPhone("9876543210");

        assertEquals(400, assertThrows(ApiException.class,
                () -> service.sendPhoneCode(caller, "98765 43210", "secret123")).getStatus().value());
    }

    @Test
    void invalidMobileIsRefused() {
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.sendPhoneCode(caller, "12345", null)).getStatus().value());
    }

    @Test
    void accountRoutesAreForLoggedInCustomers() {
        assertEquals(Set.of("CUSTOMER", "ADMIN"), AccessRules.rolesFor("PUT", "/api/account/phone"));
        assertEquals(Set.of("CUSTOMER", "ADMIN"), AccessRules.rolesFor("POST", "/api/account/phone/send-otp"));
    }
}
