package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

/** Send instanceId; the legacy weaponId equips the newest instance of that id. */
public record WeaponEquipRequest(
        @NotBlank String userId,
        Long instanceId,
        String weaponId
) {
}
