package com.swordforge.application.weapon;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.reward.FailureRewardService;
import com.swordforge.application.reward.RewardLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Breaks stored swords down into materials.
 *
 * <p>Yield per copy = the maximum of the sword's failure-reward group, so dismantling is a
 * deterministic alternative to the random materials an enhancement failure drops.
 * Locked swords, the starter sword and the equipped copy cannot be dismantled.
 */
@Service
public class WeaponDismantleService {

    private static final String STARTER_WEAPON_ID = "normal_01";
    private static final int MAX_WEAPONS_PER_REQUEST = 100;

    private final WeaponCatalogService weaponCatalogService;
    private final FailureRewardService failureRewardService;
    private final PlayerSaveService playerSaveService;
    private final RewardLogService rewardLogService;
    private final EconomyLogService economyLogService;

    public WeaponDismantleService(
            WeaponCatalogService weaponCatalogService,
            FailureRewardService failureRewardService,
            PlayerSaveService playerSaveService,
            RewardLogService rewardLogService,
            EconomyLogService economyLogService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.failureRewardService = failureRewardService;
        this.playerSaveService = playerSaveService;
        this.rewardLogService = rewardLogService;
        this.economyLogService = economyLogService;
    }

    public DismantlePreview preview(String weaponId, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("dismantle amount must be positive");
        }
        return new DismantlePreview(weaponId, amount, yieldFor(Map.of(weaponId, amount)));
    }

    @Transactional
    public DismantleResult dismantle(String userId, Map<String, Integer> requested) {
        Map<String, Integer> weapons = normalize(requested);
        Map<String, Integer> gained = yieldFor(weapons);
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            Map<String, Integer> inventory = new LinkedHashMap<>(save.weaponInventory());
            for (Map.Entry<String, Integer> entry : weapons.entrySet()) {
                String weaponId = entry.getKey();
                int amount = entry.getValue();
                if (save.lockedWeaponIds().contains(weaponId)) {
                    throw new IllegalArgumentException("weapon is locked: " + weaponId);
                }
                int reserved = weaponId.equals(save.currentWeaponId()) ? 1 : 0;
                if (inventory.getOrDefault(weaponId, 0) - reserved < amount) {
                    throw new IllegalArgumentException("not enough spare weapon copies: " + weaponId);
                }
                inventory = new LinkedHashMap<>(playerSaveService.removeWeaponCount(inventory, weaponId, amount));
            }
            Map<String, Integer> updatedInventory = playerSaveService.ensureStarterWeapon(inventory);
            return new PlayerSaveData(
                    save.userId(),
                    save.currentWeaponId(),
                    playerSaveService.mergeMaterials(save.materials(), gained),
                    save.specialItems(),
                    updatedInventory,
                    save.lockedWeaponIds(),
                    playerSaveService.deriveOwnedWeaponIds(updatedInventory),
                    save.unlockedWeaponShop(),
                    save.discoveredWeaponIds(),
                    save.highestReachedWeaponId(),
                    save.pityStacks(),
                    Instant.now()
            );
        });
        String sourceId = weapons.size() == 1 ? weapons.keySet().iterator().next() : "batch";
        rewardLogService.logMaterialRewards(userId, "weapon_dismantle", sourceId, gained);
        economyLogService.logMaterialDeltas(
                userId,
                "weapon_dismantle",
                sourceId,
                gained,
                updated.materials(),
                Map.of("dismantledWeapons", weapons)
        );
        return new DismantleResult(
                userId,
                weapons,
                gained,
                updated.materials(),
                updated.weaponInventory(),
                updated.currentWeaponId()
        );
    }

    private Map<String, Integer> yieldFor(Map<String, Integer> weapons) {
        Map<String, Integer> total = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : weapons.entrySet()) {
            WeaponDefinition weapon = weaponCatalogService.findById(entry.getKey());
            if (STARTER_WEAPON_ID.equals(weapon.id())) {
                throw new IllegalArgumentException("starter weapon cannot be dismantled");
            }
            Map<String, Integer> perCopy = failureRewardService.maxRewards(weapon.failureRewardGroup());
            for (Map.Entry<String, Integer> reward : perCopy.entrySet()) {
                total.merge(reward.getKey(), reward.getValue() * entry.getValue(), Integer::sum);
            }
        }
        return Map.copyOf(total);
    }

    private Map<String, Integer> normalize(Map<String, Integer> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new IllegalArgumentException("no weapons to dismantle");
        }
        Map<String, Integer> normalized = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                throw new IllegalArgumentException("dismantle amounts must be positive");
            }
            normalized.merge(entry.getKey(), entry.getValue(), Integer::sum);
            total += entry.getValue();
        }
        if (total > MAX_WEAPONS_PER_REQUEST) {
            throw new IllegalArgumentException("too many weapons in one dismantle request: max " + MAX_WEAPONS_PER_REQUEST);
        }
        return Map.copyOf(normalized);
    }

    public record DismantlePreview(String weaponId, int amount, Map<String, Integer> gainedMaterials) {
    }

    public record DismantleResult(
            String userId,
            Map<String, Integer> dismantledWeapons,
            Map<String, Integer> gainedMaterials,
            Map<String, Integer> remainingMaterials,
            Map<String, Integer> weaponInventory,
            String equippedWeaponId
    ) {
    }
}
