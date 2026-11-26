package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

/** weaponId -> number of stored copies to dismantle. One entry for a single sword, several for batch. */
public record WeaponDismantleRequest(
        @NotBlank String userId,
        @NotEmpty Map<String, Integer> weapons
) {
}
