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

        account = user(1L, null, "old@example.com", "hash");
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
        User saved = service.addPhone(caller, "+91 98765 43210", "123456");

        verify(otpService).verify("9876543210", "123456");
        assertEquals("9876543210", saved.getPhone());
        verify(userRepo, never()).delete(any());
    }

    @Test
    void wrongCodeSavesNothing() {
        doThrow(ApiException.badRequest("Wrong verification code.")).when(otpService).verify(any(), any());

        assertThrows(ApiException.class, () -> service.addPhone(caller, "9876543210", "000000"));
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

        service.addPhone(caller, "9876543210", "123456");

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
                () -> service.sendAddPhoneCode(caller, "9876543210"));
        assertEquals(409, e.getStatus().value());
        verify(otpService, never()).send(any());
    }

    @Test
    void accountThatAlreadyHasAMobileIsRefused() {
        account.setPhone("9000000000");

        assertEquals(409, assertThrows(ApiException.class,
                () -> service.sendAddPhoneCode(caller, "9876543210")).getStatus().value());
    }

    @Test
    void invalidMobileIsRefused() {
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.sendAddPhoneCode(caller, "12345")).getStatus().value());
    }

    @Test
    void accountRoutesAreForLoggedInCustomers() {
        assertEquals(Set.of("CUSTOMER", "ADMIN"), AccessRules.rolesFor("PUT", "/api/account/phone"));
        assertEquals(Set.of("CUSTOMER", "ADMIN"), AccessRules.rolesFor("POST", "/api/account/phone/send-otp"));
    }
}
