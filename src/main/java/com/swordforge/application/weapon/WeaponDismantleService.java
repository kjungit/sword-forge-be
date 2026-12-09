package com.swordforge.application.weapon;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.reward.FailureRewardService;
import com.swordforge.application.reward.RewardLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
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

    private static final int MAX_WEAPONS_PER_REQUEST = 100;

    private final WeaponCatalogService weaponCatalogService;
    private final FailureRewardService failureRewardService;
    private final PlayerSaveService playerSaveService;
    private final RewardLogService rewardLogService;
    private final EconomyLogService economyLogService;
    private final WeaponStorageService weaponStorageService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.form.FormService formService;

    public WeaponDismantleService(
            WeaponCatalogService weaponCatalogService,
            FailureRewardService failureRewardService,
            PlayerSaveService playerSaveService,
            RewardLogService rewardLogService,
            EconomyLogService economyLogService,
            WeaponStorageService weaponStorageService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.failureRewardService = failureRewardService;
        this.playerSaveService = playerSaveService;
        this.rewardLogService = rewardLogService;
        this.economyLogService = economyLogService;
        this.weaponStorageService = weaponStorageService;
    }

    public DismantlePreview preview(String weaponId, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("dismantle amount must be positive");
        }
        return new DismantlePreview(weaponId, amount, yieldFor(Map.of(weaponId, amount)));
    }

    /** Legacy: weapon id -> count. Resolved to spare instances (oldest first). */
    @Transactional
    public DismantleResult dismantle(String userId, Map<String, Integer> requested) {
        Map<String, Integer> weapons = normalize(requested);
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        List<Long> instanceIds = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : weapons.entrySet()) {
            if (WeaponIds.STARTER_SLOT.equals(WeaponIds.slotOf(entry.getKey()))
                    && weaponStorageService.pickSpareCount(save, entry.getKey()) < entry.getValue()) {
                throw new IllegalArgumentException("starter weapon cannot be dismantled");
            }
            instanceIds.addAll(weaponStorageService.pickSpare(save, entry.getKey(), entry.getValue(), "dismantle"));
        }
        return dismantleInstances(userId, instanceIds);
    }

    @Transactional
    public DismantleResult dismantleInstances(String userId, List<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            throw new IllegalArgumentException("no weapons to dismantle");
        }
        if (instanceIds.size() > MAX_WEAPONS_PER_REQUEST) {
            throw new IllegalArgumentException("too many weapons in one dismantle request: max " + MAX_WEAPONS_PER_REQUEST);
        }
        Map<String, Integer> dismantled = new LinkedHashMap<>();
        Map<String, Integer> gained = new LinkedHashMap<>();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            List<WeaponInstance> targets = weaponStorageService.requireSpare(save, instanceIds, "dismantle");
            dismantled.clear();
            for (WeaponInstance target : targets) {
                dismantled.merge(target.weaponId(), 1, Integer::sum);
            }
            gained.clear();
            gained.putAll(yieldFor(targets));
            return weaponStorageService.remove(save, instanceIds)
                    .withMaterials(playerSaveService.mergeMaterials(save.materials(), gained));
        });
        String sourceId = dismantled.size() == 1 ? dismantled.keySet().iterator().next() : "batch";
        rewardLogService.logMaterialRewards(userId, "weapon_dismantle", sourceId, gained);
        economyLogService.logMaterialDeltas(
                userId,
                "weapon_dismantle",
                sourceId,
                gained,
                updated.materials(),
                Map.of("dismantledWeapons", dismantled, "instanceIds", instanceIds)
        );
        return new DismantleResult(
                userId,
                Map.copyOf(dismantled),
                List.copyOf(instanceIds),
                Map.copyOf(gained),
                updated.materials(),
                updated.weaponInventory(),
                updated.currentWeaponId()
        );
    }

    /** Failure rewards per sword × the form's dismantle multiplier (plan/02: ×1, ×1.2, ×1.5, ×2), rounded. */
    private Map<String, Integer> yieldFor(List<WeaponInstance> swords) {
        Map<String, Integer> total = new LinkedHashMap<>();
        for (WeaponInstance sword : swords) {
            WeaponDefinition weapon = weaponCatalogService.findById(sword.weaponId());
            double multiplier = formService.form(sword.form()).dismantleMultiplier();
            for (Map.Entry<String, Integer> reward : failureRewardService.maxRewards(weapon.failureRewardGroup()).entrySet()) {
                total.merge(reward.getKey(), (int) Math.round(reward.getValue() * multiplier), Integer::sum);
            }
        }
        return Map.copyOf(total);
    }

    private Map<String, Integer> yieldFor(Map<String, Integer> weapons) {
        Map<String, Integer> total = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : weapons.entrySet()) {
            WeaponDefinition weapon = weaponCatalogService.findById(entry.getKey());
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
            List<Long> dismantledInstanceIds,
            Map<String, Integer> gainedMaterials,
            Map<String, Long> remainingMaterials,
            Map<String, Integer> weaponInventory,
            String equippedWeaponId
    ) {
    }
}
