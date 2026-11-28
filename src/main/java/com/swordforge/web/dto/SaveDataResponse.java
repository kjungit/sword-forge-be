package com.swordforge.web.dto;

import com.swordforge.application.weapon.StorageCapacityService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponInstance;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Save as the client sees it. {@code weapons} is the source of truth; {@code currentWeaponId},
 * {@code weaponInventory} and {@code ownedWeaponIds} are derived from it for convenience.
 */
public record SaveDataResponse(
        String userId,
        long equippedInstanceId,
        String currentWeaponId,
        List<WeaponInstance> weapons,
        // Current capacity for this player (base 30, raised by ads, missions/codex, purchase; max 200).
        int storageLimit,
        StorageInfo storage,
        List<String> unlockedLineages,
        Map<String, Integer> materials,
        Map<String, Integer> specialItems,
        Map<String, Integer> weaponInventory,
        List<String> ownedWeaponIds,
        List<String> unlockedWeaponShop,
        List<String> discoveredWeaponIds,
        String highestReachedWeaponId,
        Map<String, Integer> pityStacks,
        Instant updatedAt
) {
    public record StorageInfo(int adsWatched, int adsToNextTier, int bonusSlots, boolean purchased, int maxCapacity) {
        static StorageInfo from(com.swordforge.domain.save.StorageState state) {
            return new StorageInfo(
                    state.adsWatched(),
                    StorageCapacityService.adsToNextTier(state),
                    state.bonusSlots(),
                    state.purchased(),
                    StorageCapacityService.MAX_CAPACITY
            );
        }
    }

    public static SaveDataResponse from(PlayerSaveData saveData) {
        return new SaveDataResponse(
                saveData.userId(),
                saveData.equippedInstanceId(),
                saveData.currentWeaponId(),
                saveData.weapons(),
                StorageCapacityService.capacityOf(saveData.storage()),
                StorageInfo.from(saveData.storage()),
                saveData.unlockedLineages(),
                saveData.materials(),
                saveData.specialItems(),
                saveData.weaponInventory(),
                saveData.ownedWeaponIds(),
                saveData.unlockedWeaponShop(),
                saveData.discoveredWeaponIds(),
                saveData.highestReachedWeaponId(),
                saveData.pityStacks(),
                saveData.updatedAt()
        );
    }
}
