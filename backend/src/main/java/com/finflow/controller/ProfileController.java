package com.finflow.controller;

import com.finflow.dto.AuthDtos;
import com.finflow.service.AuthRateLimit;
import com.finflow.service.ProfileService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile")
@SecurityRequirement(name = "bearerAuth")
public class ProfileController {
    private final ProfileService profiles;
    private final AuthRateLimit limits;

    public ProfileController(ProfileService profiles, AuthRateLimit limits) {
        this.profiles = profiles;
        this.limits = limits;
    }

    @PatchMapping("/username")
    public AuthDtos.Account username(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AuthDtos.UsernameUpdate form) {
        limits.check("profile-username", jwt.getSubject(), 5);
        return profiles.changeUsername(Long.parseLong(jwt.getSubject()), form.username());
    }

    @PostMapping("/phone-change")
    public ResponseEntity<Void> requestPhoneChange(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AuthDtos.PhoneUpdate form) {
        limits.check("profile-phone-request", jwt.getSubject(), 3);
        profiles.requestPhoneChange(Long.parseLong(jwt.getSubject()), form.phone());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/phone-change/verify")
    public AuthDtos.Account confirmPhoneChange(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AuthDtos.PhoneCode form) {
        limits.check("profile-phone-verify", jwt.getSubject(), 8);
        return profiles.confirmPhoneChange(Long.parseLong(jwt.getSubject()), form.otp());
    }
}
