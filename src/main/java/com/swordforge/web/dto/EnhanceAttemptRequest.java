package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * Enhance the equipped sword. Send {@code instanceId} (must be the equipped instance); the legacy
 * {@code weaponId} is still accepted and must match the equipped sword.
 */
public record EnhanceAttemptRequest(
        @NotBlank String userId,
        Long instanceId,
        String weaponId,
        boolean useProtection,
        String rateBoostItemId,
        // Stored sword instances fed as support materials (max 3).
        List<Long> supportInstanceIds
) {
}
