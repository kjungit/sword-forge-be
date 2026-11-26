package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.Map;

public record EnhanceAttemptRequest(
        @NotBlank String userId,
        @NotBlank String weaponId,
        boolean useProtection,
        String rateBoostItemId,
        // Optional stored swords fed as support materials: weaponId -> count (max 3 in total).
        Map<String, Integer> supportWeapons
) {
}
