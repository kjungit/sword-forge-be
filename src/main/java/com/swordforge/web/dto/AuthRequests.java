package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthRequests {

    private AuthRequests() {
    }

    /** deviceId: optional, only recorded (hashed). */
    public record Guest(@Size(max = 200) String deviceId) {
    }

    public record Refresh(@NotBlank String refreshToken) {
    }
}
