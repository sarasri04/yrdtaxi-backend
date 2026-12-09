package com.yrdtaxi.controller;

import com.yrdtaxi.dto.LoginRequest;
import com.yrdtaxi.dto.RegisterRequest;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.security.JwtService;
import com.yrdtaxi.security.RateLimiter;
import org.springframework.mock.web.MockHttpServletRequest;
import com.yrdtaxi.exception.ApiException;
import com.yrdtaxi.service.OtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AuthControllerTest {

    private UserRepository userRepo;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private AuthController controller;
    private OtpService otpService;

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        when(userRepo.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        controller = new AuthController();
        ReflectionTestUtils.setField(controller, "userRepo", userRepo);
        ReflectionTestUtils.setField(controller, "passwordEncoder", encoder);
        ReflectionTestUtils.setField(controller, "jwtService", jwtService);
        otpService = mock(OtpService.class);
        ReflectionTestUtils.setField(controller, "rateLimiter", new RateLimiter());
        ReflectionTestUtils.setField(controller, "otpService", otpService);
    }

    private final JwtService jwtService = new JwtService("", 60_000);

    @Test
    void loginReturnsVerifiableJwt() {
        when(userRepo.findByEmail("test@example.com")).thenReturn(storedUser(encoder.encode("secret123")));

        ResponseEntity<?> res = controller.login(login("test@example.com", "secret123"));
        String token = (String) ((Map<?, ?>) res.getBody()).get("token");

        AuthUser user = jwtService.parse(token);
        assertNotNull(user);
        assertEquals("test@example.com", user.email());
        assertEquals("CUSTOMER", user.role());
        assertEquals(1L, user.id());
    }

    private RegisterRequest register(String role, String password) {
        RegisterRequest r = new RegisterRequest();
        r.setName("Test");
        r.setEmail("test@example.com");
        r.setPassword(password);
        r.setRole(role);
        r.setPhone("98765 43210");
        r.setOtp("123456");
        return r;
    }

    private LoginRequest login(String email, String password) {
        LoginRequest r = new LoginRequest();
        r.setEmail(email);
        r.setPassword(password);
        return r;
    }

    private User storedUser(String password) {
        User u = new User();
        u.setId(1L);
        u.setName("Test");
        u.setEmail("test@example.com");
        u.setPassword(password);
        u.setRole("CUSTOMER");
        return u;
    }

    @Test
    void registerRejectsAdminRole() {
        ResponseEntity<?> res = controller.register(register("ADMIN", "secret123"));
        assertEquals(403, res.getStatusCode().value());

        ResponseEntity<?> lower = controller.register(register("admin", "secret123"));
        assertEquals(403, lower.getStatusCode().value());

        verify(userRepo, never()).save(any());
    }

    @Test
    void registerRejectsUnknownRole() {
        ResponseEntity<?> res = controller.register(register("SUPERUSER", "secret123"));
        assertEquals(400, res.getStatusCode().value());
        verify(userRepo, never()).save(any());
    }

    @Test
    void registerRejectsShortPassword() {
        ResponseEntity<?> res = controller.register(register("CUSTOMER", "123"));
        assertEquals(400, res.getStatusCode().value());
        verify(userRepo, never()).save(any());
    }

    @Test
    void registerDefaultsToCustomerAndHashesPassword() {
        ResponseEntity<?> res = controller.register(register(null, "secret123"));
        assertEquals(200, res.getStatusCode().value());

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(saved.capture());

        assertEquals("CUSTOMER", saved.getValue().getRole());
        assertNotEquals("secret123", saved.getValue().getPassword());
        assertTrue(encoder.matches("secret123", saved.getValue().getPassword()));
    }

    @Test
    void registerAllowsDriver() {
        ResponseEntity<?> res = controller.register(register("driver", "secret123"));
        assertEquals(200, res.getStatusCode().value());
        assertEquals("DRIVER", ((Map<?, ?>) res.getBody()).get("role"));
    }

    @Test
    void loginWithHashedPassword() {
        when(userRepo.findByEmail("test@example.com")).thenReturn(storedUser(encoder.encode("secret123")));

        assertEquals(200, controller.login(login("test@example.com", "secret123")).getStatusCode().value());
        assertEquals(401, controller.login(login("test@example.com", "wrong")).getStatusCode().value());
    }

    @Test
    void loginUnknownEmailGivesSameErrorAsWrongPassword() {
        when(userRepo.findByEmail("test@example.com")).thenReturn(storedUser(encoder.encode("secret123")));

        ResponseEntity<?> unknown = controller.login(login("nobody@example.com", "secret123"));
        ResponseEntity<?> wrong = controller.login(login("test@example.com", "wrong"));

        assertEquals(401, unknown.getStatusCode().value());
        assertEquals(unknown.getBody(), wrong.getBody());
    }

    @Test
    void legacyPlainTextPasswordIsUpgradedOnLogin() {
        User legacy = storedUser("oldpass");
        when(userRepo.findByEmail("test@example.com")).thenReturn(legacy);

        assertEquals(200, controller.login(login("test@example.com", "oldpass")).getStatusCode().value());

        verify(userRepo).save(legacy);
        assertNotEquals("oldpass", legacy.getPassword());
        assertTrue(encoder.matches("oldpass", legacy.getPassword()));
    }

    @Test
    void legacyPlainTextWrongPasswordIsNotUpgraded() {
        User legacy = storedUser("oldpass");
        when(userRepo.findByEmail("test@example.com")).thenReturn(legacy);

        assertEquals(401, controller.login(login("test@example.com", "nope")).getStatusCode().value());
        verify(userRepo, never()).save(any());
        assertEquals("oldpass", legacy.getPassword());
    }

    // ---------- mobile + OTP ----------

    @Test
    void registerStoresNormalizedMobileAndEmailIsOptional() {
        RegisterRequest r = register("CUSTOMER", "secret123");
        r.setEmail("");
        r.setPhone("+91 98765-43210");

        ResponseEntity<?> res = controller.register(r);

        assertEquals(200, res.getStatusCode().value());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepo).save(saved.capture());
        assertEquals("9876543210", saved.getValue().getPhone());
        assertNull(saved.getValue().getEmail());
        verify(otpService).verify("9876543210", "123456");
    }

    @Test
    void registerNeedsValidMobile() {
        RegisterRequest r = register("CUSTOMER", "secret123");
        r.setPhone("12345");
        assertEquals(400, controller.register(r).getStatusCode().value());
        verify(userRepo, never()).save(any());
    }

    @Test
    void registerWithWrongOtpSavesNothing() {
        doThrow(ApiException.badRequest("Wrong verification code."))
                .when(otpService).verify(anyString(), any());

        ResponseEntity<?> res = controller.register(register("CUSTOMER", "secret123"));

        assertEquals(400, res.getStatusCode().value());
        assertEquals("Wrong verification code.", res.getBody());
        verify(userRepo, never()).save(any());
    }

    @Test
    void registeredMobileCannotRegisterAgain() {
        User existing = storedUser(encoder.encode("secret123"));
        existing.setPhone("9876543210");
        when(userRepo.findByPhone("9876543210")).thenReturn(existing);

        assertEquals(409, controller.register(register("CUSTOMER", "other123")).getStatusCode().value());
        assertEquals(409, controller.sendRegisterOtp(Map.of("phone", "9876543210"), clientAt("1.2.3.4")).getStatusCode().value());
        verify(otpService, never()).send(any());
        verify(userRepo, never()).save(any());
    }

    @Test
    void registerTakesOverGuestProfileInsteadOfDuplicating() {
        User guest = new User();
        guest.setId(7L);
        guest.setName("Guest name");
        guest.setPhone("9876543210");
        guest.setEmail("typed-on-booking@example.com");
        guest.setRole("CUSTOMER");
        when(userRepo.findByPhone("9876543210")).thenReturn(guest);

        ResponseEntity<?> res = controller.register(register("CUSTOMER", "secret123"));

        assertEquals(200, res.getStatusCode().value());
        assertEquals(7L, ((Map<?, ?>) res.getBody()).get("id"));
        assertEquals("Test", guest.getName());
        assertEquals("test@example.com", guest.getEmail());
        assertTrue(guest.hasPassword());
    }

    @Test
    void registerRejectsEmailOfAnotherAccount() {
        User other = storedUser("x");
        other.setId(99L);
        when(userRepo.findAllByEmailIgnoreCase("test@example.com")).thenReturn(java.util.List.of(other));

        assertEquals(409, controller.register(register("CUSTOMER", "secret123")).getStatusCode().value());
        verify(otpService, never()).verify(any(), any());
    }

    @Test
    void loginWithMobileNumber() {
        User u = storedUser(encoder.encode("secret123"));
        u.setPhone("9876543210");
        when(userRepo.findByPhone("9876543210")).thenReturn(u);

        ResponseEntity<?> res = controller.login(login("98765 43210", "secret123"));

        assertEquals(200, res.getStatusCode().value());
        AuthUser user = jwtService.parse((String) ((Map<?, ?>) res.getBody()).get("token"));
        assertEquals("9876543210", user.phone());
    }

    @Test
    void guestProfileWithoutPasswordCannotLogIn() {
        User guest = storedUser(null);
        guest.setPhone("9876543210");
        when(userRepo.findByPhone("9876543210")).thenReturn(guest);

        assertEquals(401, controller.login(login("9876543210", "anything")).getStatusCode().value());
    }

    // ---------- send-otp rate limits ----------

    private static MockHttpServletRequest clientAt(String ip) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setRemoteAddr(ip);
        return req;
    }

    @Test
    void sendOtpIsLimitedPerMobileNumberFromAnyAddress() {
        for (int i = 0; i < RateLimiter.OTP_PER_PHONE_HOUR.max(); i++) {
            assertEquals(200, controller.sendRegisterOtp(
                    Map.of("phone", "9876543210"), clientAt("10.0.0." + i)).getStatusCode().value());
        }

        ResponseEntity<?> blocked = controller.sendRegisterOtp(
                Map.of("phone", "9876543210"), clientAt("10.0.0.99"));

        assertEquals(429, blocked.getStatusCode().value());
        verify(otpService, times(RateLimiter.OTP_PER_PHONE_HOUR.max())).send("9876543210");
        // another number is not affected
        assertEquals(200, controller.sendRegisterOtp(
                Map.of("phone", "9123456789"), clientAt("10.0.0.99")).getStatusCode().value());
    }

    @Test
    void sendOtpIsLimitedPerAddressEvenForInvalidOrRegisteredNumbers() {
        for (int i = 0; i < RateLimiter.OTP_PER_IP_HOUR.max(); i++) {
            controller.sendRegisterOtp(Map.of("phone", "12345"), clientAt("1.2.3.4"));
        }

        ResponseEntity<?> blocked = controller.sendRegisterOtp(
                Map.of("phone", "9876543210"), clientAt("1.2.3.4"));

        assertEquals(429, blocked.getStatusCode().value());
        verify(otpService, never()).send(any());
    }
}
