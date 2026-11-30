package com.yrdtaxi.controller;

import com.yrdtaxi.dto.LoginRequest;
import com.yrdtaxi.dto.RegisterRequest;
import com.yrdtaxi.model.User;
import com.yrdtaxi.repository.UserRepository;
import com.yrdtaxi.security.AuthUser;
import com.yrdtaxi.security.JwtService;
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
import static org.mockito.Mockito.*;

class AuthControllerTest {

    private UserRepository userRepo;
    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private AuthController controller;

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        when(userRepo.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        controller = new AuthController();
        ReflectionTestUtils.setField(controller, "userRepo", userRepo);
        ReflectionTestUtils.setField(controller, "passwordEncoder", encoder);
        ReflectionTestUtils.setField(controller, "jwtService", jwtService);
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
}
