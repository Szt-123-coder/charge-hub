package com.chargehub.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Pattern(regexp = "^1\\d{10}$", message = "手机号格式不正确") String phone,
            @NotBlank @Size(min = 6, max = 32) String password,
            @NotBlank @Size(max = 20) String nickname) {
    }

    public record LoginRequest(@NotBlank String phone, @NotBlank String password) {
    }

    public record TokenResponse(String token, long expiresIn, Long userId, String nickname, String role) {
    }

    public record MeResponse(Long userId, String phone, String nickname, String role) {
    }
}
