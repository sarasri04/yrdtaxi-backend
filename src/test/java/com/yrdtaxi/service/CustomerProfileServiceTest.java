package com.yrdtaxi.service;

import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.BookingRepository;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AuthUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** One profile per mobile: created on a guest's first booking, reused afterwards (no DB). */
class CustomerProfileServiceTest {

    private UserRepository userRepo;
    private BookingRepository bookingRepo;
    private CustomerProfileService service;

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        bookingRepo = mock(BookingRepository.class);
        when(userRepo.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) u.setId(50L);
            return u;
        });
        when(userRepo.findAllByEmailIgnoreCase(any())).thenReturn(List.of());
        when(bookingRepo.findByCustomerPhoneIn(any())).thenReturn(List.of());

        service = new CustomerProfileService();
        ReflectionTestUtils.setField(service, "userRepo", userRepo);
        ReflectionTestUtils.setField(service, "bookingRepo", bookingRepo);
    }

    private static Booking booking(String phone, String email) {
        Booking b = new Booking();
        b.setCustomerName("Ravi");
        b.setCustomerPhone(phone);
        b.setCustomerEmail(email);
        return b;
    }

    private static User profile(long id, String phone, String email, String password) {
        User u = new User();
        u.setId(id);
        u.setName("Ravi");
        u.setPhone(phone);
        u.setEmail(email);
        u.setPassword(password);
        u.setRole("CUSTOMER");
        return u;
    }

    @Test
    void guestFirstBookingCreatesProfileWithoutPassword() {
        Booking b = booking("+91 98765 43210", "ravi@gmail.com");

        service.attachCustomer(b, null);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(saved.capture());
        assertEquals("9876543210", saved.getValue().getPhone());
        assertEquals("ravi@gmail.com", saved.getValue().getEmail());
        assertEquals("CUSTOMER", saved.getValue().getRole());
        assertFalse(saved.getValue().hasPassword());
        assertEquals(50L, b.getCustomerUserId());
        assertEquals("9876543210", b.getCustomerPhone());
    }

    @Test
    void secondBookingReusesProfileAndFillsEmailOnFile() {
        when(userRepo.findByPhone("9876543210")).thenReturn(profile(7L, "9876543210", "ravi@gmail.com", null));
        Booking b = booking("9876543210", "");

        service.attachCustomer(b, null);

        verify(userRepo, never()).save(any());
        assertEquals(7L, b.getCustomerUserId());
        assertEquals("ravi@gmail.com", b.getCustomerEmail());
    }

    @Test
    void emailOfAnotherProfileIsRejected() {
        when(userRepo.findByPhone("9876543210")).thenReturn(profile(7L, "9876543210", null, null));
        when(userRepo.findAllByEmailIgnoreCase("other@gmail.com"))
                .thenReturn(List.of(profile(8L, "9000000000", "other@gmail.com", "hash")));

        ApiException e = assertThrows(ApiException.class,
                () -> service.attachCustomer(booking("9876543210", "other@gmail.com"), null));
        assertEquals(409, e.getStatus().value());
        verify(userRepo, never()).save(any());
    }

    @Test
    void newMobileWithEmailOfProfileThatHasAnotherMobileIsRejected() {
        when(userRepo.findAllByEmailIgnoreCase("ravi@gmail.com"))
                .thenReturn(List.of(profile(7L, "9876543210", "ravi@gmail.com", null)));

        assertThrows(ApiException.class,
                () -> service.attachCustomer(booking("9123456789", "ravi@gmail.com"), null));
        verify(userRepo, never()).save(any());
    }

    @Test
    void guestBookingNeverSetsMobileOnRegisteredAccount() {
        // Account registered by email before mobiles existed.
        User account = profile(7L, null, "ravi@gmail.com", "hash");
        when(userRepo.findAllByEmailIgnoreCase("ravi@gmail.com")).thenReturn(List.of(account));

        Booking b = booking("9123456789", "ravi@gmail.com");
        service.attachCustomer(b, null);

        assertNull(account.getPhone());
        verify(userRepo, never()).save(any());
        assertEquals(7L, b.getCustomerUserId());
    }

    @Test
    void loggedInCustomerBookingIsTheirsAndCreatesNoProfile() {
        AuthUser me = new AuthUser(3L, "me@gmail.com", "Me", "CUSTOMER", "9000000000");
        Booking b = booking("9876543210", "someone@gmail.com");

        service.attachCustomer(b, me);

        assertEquals(3L, b.getCustomerUserId());
        assertEquals("me@gmail.com", b.getCustomerEmail());
        verify(userRepo, never()).save(any());
    }

    @Test
    void invalidMobileIsRejected() {
        assertThrows(ApiException.class, () -> service.attachCustomer(booking("12345", null), null));
    }

    @Test
    void clientCannotChooseTheProfile() {
        Booking b = booking("9876543210", null);
        b.setCustomerUserId(1L); // e.g. sent by a tampered client

        service.attachCustomer(b, null);

        assertEquals(50L, b.getCustomerUserId());
    }

    @Test
    void lookupShowsNameAndMaskedEmailOnly() {
        when(userRepo.findByPhone("9876543210")).thenReturn(profile(7L, "9876543210", "ravi@gmail.com", null));

        Map<String, Object> r = service.lookup("98765 43210");

        assertEquals(true, r.get("found"));
        assertEquals("Ravi", r.get("name"));
        assertEquals("ra***@gmail.com", r.get("maskedEmail"));
        assertFalse(r.containsValue("ravi@gmail.com"));
    }

    @Test
    void lookupUsesLatestOldBookingWhenNoProfile() {
        Booking old = booking("9876543210", "ravi@gmail.com");
        old.setId(5L);
        when(bookingRepo.findByCustomerPhoneIn(any())).thenReturn(List.of(old));

        assertEquals(true, service.lookup("9876543210").get("found"));
        assertEquals(false, service.lookup("12345").get("found")); // not a mobile number
    }
}
