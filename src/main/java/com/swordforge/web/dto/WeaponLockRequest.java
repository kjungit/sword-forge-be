package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

/** Send instanceId; the legacy weaponId locks or unlocks every instance of that id. */
public record WeaponLockRequest(
        @NotBlank String userId,
        Long instanceId,
        String weaponId
) {
}
