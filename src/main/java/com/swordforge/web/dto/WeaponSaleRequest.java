package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** Send instanceIds; the legacy weaponId + amount sells spare instances, oldest first. */
public record WeaponSaleRequest(
        @NotBlank String userId,
        List<Long> instanceIds,
        String weaponId,
        Integer amount
) {
}
