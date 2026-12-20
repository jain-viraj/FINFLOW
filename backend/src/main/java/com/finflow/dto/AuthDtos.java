package com.finflow.dto;

import com.finflow.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {}

    private static final String USERNAME = "[A-Za-z0-9_.-]{3,32}";
    private static final String PHONE = "[+][1-9][0-9]{7,14}";

    public record Registration(
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Pattern(regexp = USERNAME) String username,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = PHONE) String phone,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotBlank @Size(max = 72) String confirmPassword) {}

    public record Login(
            @NotBlank @Size(max = 254) String identifier,
            @NotBlank @Size(max = 72) String password) {}

    public record UsernameUpdate(@NotBlank @Pattern(regexp = USERNAME) String username) {}
    public record PhoneUpdate(@NotBlank @Pattern(regexp = PHONE) String phone) {}
    public record PhoneCode(@NotBlank @Pattern(regexp = "[0-9]{6}") String otp) {}

    public record Recovery(
            @NotBlank @Email @Size(max = 254) String email) {}

    public record Verification(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = "[0-9]{6}") String otp) {}

    public record Reset(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String resetToken,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotBlank @Size(max = 72) String confirmPassword) {}

    public record Account(Long id, String fullName, String username, String email, String phone) {
        public static Account from(User user) {
            return new Account(user.getId(), user.getFullName(), user.getUsername(), user.getEmail(), user.getPhone());
        }
    }

    public record Session(String accessToken, long expiresIn, Account account) {}

    public record ResetGrant(String resetToken) {}
}
