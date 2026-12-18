package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record WeaponPurchaseRequest(
        @NotBlank String userId,
        @NotBlank String weaponId,
        // 형태 지정권: base, refined or grand (not relic); null rolls the form
        String form
) {
}

