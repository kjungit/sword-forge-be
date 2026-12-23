package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;

/**
 * Send instanceIds (max 100). The legacy {@code weapons} map (weapon id -> count) is still accepted and
 * resolved to spare instances, oldest first.
 */
public record WeaponDismantleRequest(
        @NotBlank String userId,
        List<Long> instanceIds,
        Map<String, Integer> weapons
) {
}
