package com.swordforge.web.dto;

import com.swordforge.domain.weapon.WeaponInstance;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Admin save replacement. Send {@code weapons} + {@code equippedInstanceId} (instance form), or the legacy
 * {@code weaponInventory} + {@code currentWeaponId} counts, which the server expands into base-form instances.
 */
public record SaveUpsertRequest(
        List<WeaponInstance> weapons,
        Long equippedInstanceId,
        Long nextInstanceId,
        List<String> unlockedLineages,
        String currentWeaponId,
        @NotNull Map<String, Integer> materials,
        @NotNull Map<String, Integer> specialItems,
        Map<String, Integer> weaponInventory,
        List<String> lockedWeaponIds,
        List<String> ownedWeaponIds,
        @NotNull List<String> unlockedWeaponShop,
        @NotNull List<String> discoveredWeaponIds,
        String highestReachedWeaponId,
        Map<String, Integer> pityStacks
) {
}
