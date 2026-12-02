package com.swordforge.application.shop;

import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.reward.RewardLogService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.weapon.WeaponInstance;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WeaponPurchaseService {

    private final WeaponCatalogService weaponCatalogService;
    private final PlayerSaveService playerSaveService;
    private final WeaponPurchaseCostService weaponPurchaseCostService;
    private final WeaponSalePriceService weaponSalePriceService;
    private final RewardLogService rewardLogService;
    private final EconomyLogService economyLogService;
    private final WeaponStorageService weaponStorageService;

    public WeaponPurchaseService(
            WeaponCatalogService weaponCatalogService,
            PlayerSaveService playerSaveService,
            WeaponPurchaseCostService weaponPurchaseCostService,
            WeaponSalePriceService weaponSalePriceService,
            RewardLogService rewardLogService,
            EconomyLogService economyLogService,
            WeaponStorageService weaponStorageService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.playerSaveService = playerSaveService;
        this.weaponPurchaseCostService = weaponPurchaseCostService;
        this.weaponSalePriceService = weaponSalePriceService;
        this.rewardLogService = rewardLogService;
        this.economyLogService = economyLogService;
        this.weaponStorageService = weaponStorageService;
    }

    public PurchasePreview preview(String weaponId) {
        WeaponDefinition weapon = weaponCatalogService.findById(weaponId);
        return new PurchasePreview(weapon.id(), calculateCost(weapon));
    }

    /** Exchange shop: materials for a sword made before. The new instance is equipped. */
    @Transactional
    public PurchaseResult purchase(String userId, String requestedWeaponId) {
        WeaponDefinition weapon = weaponCatalogService.findById(requestedWeaponId);
        String weaponId = weapon.id();
        Map<String, Integer> cost = calculateCost(weapon);
        final long[] instanceId = {0L};
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            if (!save.unlockedWeaponShop().contains(weaponId)) {
                throw new IllegalArgumentException("weapon is not unlocked yet: " + weaponId);
            }
            if (!save.unlockedLineages().contains(weapon.lineage())) {
                throw new IllegalArgumentException("lineage is not unlocked: " + weapon.lineage());
            }
            if (weaponStorageService.isFull(save)) {
                throw new IllegalArgumentException("weapon storage is full");
            }
            WeaponStorageService.Added added = weaponStorageService.add(
                    save.withMaterials(PlayerSaveService.deductMaterials(save.materials(), cost)), weaponId, "exchange");
            instanceId[0] = added.instance().instanceId();
            PlayerSaveData next = added.save().withEquipped(added.instance().instanceId());
            return next.withProgress(
                    playerSaveService.appendUnique(next.unlockedWeaponShop(), weaponId),
                    playerSaveService.appendUnique(next.discoveredWeaponIds(), weaponId),
                    next.highestReachedWeaponId()
            );
        });
        economyLogService.logMaterialDeltas(
                userId,
                "weapon_purchase_cost",
                weaponId,
                negate(cost),
                updated.materials(),
                Map.of("weaponId", weaponId, "instanceId", instanceId[0])
        );

        return new PurchaseResult(userId, weaponId, instanceId[0], cost, updated.materials(), updated.currentWeaponId());
    }

    public SalePreview salePreview(String weaponId) {
        weaponCatalogService.findById(weaponId);
        return salePreview(null, weaponId, 1);
    }

    public SalePreview salePreview(String userId, String weaponId, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("sale amount must be positive");
        }
        weaponId = weaponCatalogService.findById(weaponId).id();
        long investedGold = weaponSalePriceService.investedGoldFor(weaponId);
        long unitGoldPrice = weaponSalePriceService.findPrice(weaponId);
        // The equipped sword cannot be sold, so a sale never changes the equipped sword.
        boolean willFallbackToStarter = false;
        return new SalePreview(
                weaponId,
                investedGold,
                unitGoldPrice,
                weaponSalePriceService.profitMultiplierFor(weaponId),
                willFallbackToStarter,
                unitGoldPrice,
                Math.multiplyExact(unitGoldPrice, (long) amount)
        );
    }

    /** Legacy: sells spare instances of a weapon id (oldest first). */
    @Transactional
    public SaleResult sell(String userId, String weaponId, int amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("sale amount must be positive");
        }
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        return sellInstances(userId, weaponStorageService.pickSpare(save, weaponId, amount, "sale"));
    }

    /** Sells instances. Equipped, locked and starter swords are rejected. */
    @Transactional
    public SaleResult sellInstances(String userId, List<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            throw new IllegalArgumentException("no weapons to sell");
        }
        Map<String, Integer> sold = new LinkedHashMap<>();
        final long[] totalGold = {0L};
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            List<WeaponInstance> targets = weaponStorageService.requireSpare(save, instanceIds, "sale");
            sold.clear();
            totalGold[0] = 0;
            for (WeaponInstance target : targets) {
                sold.merge(target.weaponId(), 1, Integer::sum);
                totalGold[0] += weaponSalePriceService.findPrice(target.weaponId());
            }
            return weaponStorageService.remove(save, instanceIds)
                    .withMaterials(playerSaveService.addGold(save.materials(), totalGold[0]));
        });
        String weaponId = sold.size() == 1 ? sold.keySet().iterator().next() : "batch";
        int amount = instanceIds.size();
        long investedGold = sold.size() == 1 ? weaponSalePriceService.investedGoldFor(weaponId) : 0L;
        double profitMultiplier = sold.size() == 1 ? weaponSalePriceService.profitMultiplierFor(weaponId) : 0.0;
        long unitGoldPrice = sold.size() == 1 ? weaponSalePriceService.findPrice(weaponId) : 0L;
        rewardLogService.logMaterialRewards(userId, "weapon_sale", weaponId, Map.of(PlayerSaveService.GOLD_MATERIAL_ID, totalGold[0]));
        economyLogService.logMaterialDeltas(
                userId,
                "weapon_sale",
                weaponId,
                Map.of(PlayerSaveService.GOLD_MATERIAL_ID, totalGold[0]),
                updated.materials(),
                Map.of(
                        "weaponId", weaponId,
                        "amount", amount,
                        "instanceIds", List.copyOf(instanceIds),
                        "soldWeapons", Map.copyOf(sold)
                )
        );

        return new SaleResult(
                userId,
                weaponId,
                amount,
                List.copyOf(instanceIds),
                investedGold,
                profitMultiplier,
                false,
                unitGoldPrice,
                totalGold[0],
                playerSaveService.goldOf(updated.materials()),
                updated.currentWeaponId(),
                updated.weaponInventory()
        );
    }

    private Map<String, Integer> calculateCost(WeaponDefinition weapon) {
        return weaponPurchaseCostService.findCost(weapon.id());
    }

    private Map<String, Integer> negate(Map<String, Integer> values) {
        Map<String, Integer> negated = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : values.entrySet()) {
            negated.put(entry.getKey(), -entry.getValue());
        }
        return Map.copyOf(negated);
    }

    public record PurchasePreview(
            String weaponId,
            Map<String, Integer> cost
    ) {
    }

    public record PurchaseResult(
            String userId,
            String weaponId,
            long instanceId,
            Map<String, Integer> cost,
            Map<String, Long> remainingMaterials,
            String equippedWeaponId
    ) {
    }

    public record SalePreview(
            String weaponId,
            long investedGold,
            long sellGold,
            double profitMultiplier,
            boolean willFallbackToStarter,
            long unitGoldPrice,
            long totalGold
    ) {
    }

    public record SaleResult(
            String userId,
            String weaponId,
            int amount,
            List<Long> instanceIds,
            long investedGold,
            double profitMultiplier,
            boolean willFallbackToStarter,
            long unitGoldPrice,
            long totalGold,
            long remainingGold,
            String equippedWeaponId,
            Map<String, Integer> weaponInventory
    ) {
    }
}
