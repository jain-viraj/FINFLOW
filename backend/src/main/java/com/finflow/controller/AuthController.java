package com.finflow.controller;

import com.finflow.dto.AuthDtos;
import com.finflow.service.AuthRateLimit;
import com.finflow.service.AuthService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final String COOKIE = "finflow_refresh";
    private final AuthService auth;
    private final AuthRateLimit limits;
    private final boolean secureCookie;
    private final com.finflow.service.PaymentService payments;

    public AuthController(AuthService auth, AuthRateLimit limits,com.finflow.service.PaymentService payments,
            @Value("${finflow.auth.secure-cookie}") boolean secureCookie) {
        this.auth = auth;
        this.limits = limits;
        this.secureCookie = secureCookie;
        this.payments=payments;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token, jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/register")
    public ResponseEntity<AuthDtos.Session> register(@Valid @RequestBody AuthDtos.Registration form,
            HttpServletRequest request) {
        limits.check("register", request.getRemoteAddr(), 5);
        return session(HttpStatus.CREATED, auth.register(form));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthDtos.Session> login(@Valid @RequestBody AuthDtos.Login form,
            HttpServletRequest request) {
        limits.check("login-ip", request.getRemoteAddr(), 20);
        limits.check("login-account", form.identifier().strip().toLowerCase(Locale.ROOT), 10);
        var issued=auth.login(form);
        try { payments.process(issued.session().account().id()); }
        catch(RuntimeException failure) { org.slf4j.LoggerFactory.getLogger(AuthController.class).warn("Tracked-payment catch-up will retry on dashboard load."); }
        return session(HttpStatus.OK,issued);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthDtos.Session> refresh(
            @CookieValue(name = COOKIE, required = false) String raw, HttpServletRequest request) {
        limits.check("refresh", request.getRemoteAddr(), 60);
        return session(HttpStatus.OK, auth.refresh(raw));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String raw,
            HttpServletRequest request) {
        limits.check("logout", request.getRemoteAddr(), 60);
        auth.logout(raw);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgot(@Valid @RequestBody AuthDtos.Recovery form, HttpServletRequest request) {
        limits.check("forgot-ip", request.getRemoteAddr(), 8);
        limits.check("forgot-email", form.email().strip().toLowerCase(Locale.ROOT), 3);
        auth.requestOtp(form);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<AuthDtos.ResetGrant> verify(@Valid @RequestBody AuthDtos.Verification form,
            HttpServletRequest request) {
        limits.check("verify-ip", request.getRemoteAddr(), 20);
        limits.check("verify-email", form.email().strip().toLowerCase(Locale.ROOT), 8);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(auth.verifyOtp(form));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> reset(@Valid @RequestBody AuthDtos.Reset form, HttpServletRequest request) {
        limits.check("reset-password", request.getRemoteAddr(), 10);
        auth.reset(form);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    public AuthDtos.Account me(@AuthenticationPrincipal Jwt jwt) {
        return auth.account(Long.parseLong(jwt.getSubject()));
    }

    private ResponseEntity<AuthDtos.Session> session(HttpStatus status, AuthService.Issued issued) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(issued.refresh(), issued.refreshLifetime()))
                .body(issued.session());
    }

    private String cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(secureCookie)
                .path("/api/auth").sameSite("Strict").maxAge(maxAge).build().toString();
    }
}
