package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

/** "보관하고 처음부터": keep the equipped sword in storage and equip the lineage starter. */
public record WeaponRestartRequest(
        @NotBlank String userId,
        @NotBlank String lineage
) {
}
