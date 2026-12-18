package com.swordforge.application.enhance;

import com.swordforge.domain.enhance.EnhanceAttemptEntity;
import com.swordforge.domain.enhance.EnhanceAttemptRepository;
import com.swordforge.domain.enhance.EnhanceTableDefinition;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.reward.RewardLogService;
import com.swordforge.application.reward.FailureRewardService;
import com.swordforge.application.item.SpecialItemCatalogService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.weapon.WeaponInstance;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.domain.enhance.EnhanceOutcome;
import com.swordforge.domain.item.SpecialItemDefinition;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class EnhanceService {

    private final com.swordforge.application.option.EssenceService essenceService;
    private final com.swordforge.application.form.FormService formService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.forge.FacilityService facilityService;

    private static final double PITY_STACK_RATE_BONUS = 0.02;
    private static final double MAX_PITY_RATE_BONUS = 0.20;

    private final WeaponCatalogService weaponCatalogService;
    private final EnhanceTableService enhanceTableService;
    private final PlayerSaveService playerSaveService;
    private final EnhanceAttemptRepository enhanceAttemptRepository;
    private final FailureRewardService failureRewardService;
    private final RewardLogService rewardLogService;
    private final SpecialItemCatalogService specialItemCatalogService;
    private final EnhanceCostService enhanceCostService;
    private final EconomyLogService economyLogService;
    private final EnhanceSupportService enhanceSupportService;
    private final WeaponStorageService weaponStorageService;
    private final ObjectMapper objectMapper;

    public EnhanceService(
            WeaponCatalogService weaponCatalogService,
            EnhanceTableService enhanceTableService,
            PlayerSaveService playerSaveService,
            EnhanceAttemptRepository enhanceAttemptRepository,
            FailureRewardService failureRewardService,
            RewardLogService rewardLogService,
            SpecialItemCatalogService specialItemCatalogService,
            EnhanceCostService enhanceCostService,
            EconomyLogService economyLogService,
            EnhanceSupportService enhanceSupportService,
            WeaponStorageService weaponStorageService,
            ObjectMapper objectMapper,
            com.swordforge.application.option.EssenceService essenceService,
            com.swordforge.application.form.FormService formService
    ) {
        this.essenceService = essenceService;
        this.formService = formService;
        this.weaponCatalogService = weaponCatalogService;
        this.enhanceTableService = enhanceTableService;
        this.playerSaveService = playerSaveService;
        this.enhanceAttemptRepository = enhanceAttemptRepository;
        this.failureRewardService = failureRewardService;
        this.rewardLogService = rewardLogService;
        this.specialItemCatalogService = specialItemCatalogService;
        this.enhanceCostService = enhanceCostService;
        this.economyLogService = economyLogService;
        this.enhanceSupportService = enhanceSupportService;
        this.weaponStorageService = weaponStorageService;
        this.objectMapper = objectMapper;
    }

    public EnhancePreview preview(String weaponId, boolean useProtection) {
        return preview(null, weaponId, useProtection, null);
    }

    public EnhancePreview preview(String userId, String weaponId, boolean useProtection) {
        return preview(userId, weaponId, useProtection, null);
    }

    public EnhancePreview preview(String userId, String weaponId, boolean useProtection, String rateBoostItemId) {
        return preview(userId, weaponId, useProtection, rateBoostItemId, List.of());
    }

    public EnhancePreview preview(
            String userId,
            String weaponId,
            boolean useProtection,
            String rateBoostItemId,
            List<Long> supportInstanceIds
    ) {
        WeaponDefinition weapon = weaponCatalogService.findById(weaponId);
        weaponId = weapon.id();
        EnhanceTableDefinition table = enhanceTableService.findByWeaponId(weaponId);
        String nextWeaponId = weapon.nextWeaponId() != null && weaponCatalogService.exists(weapon.nextWeaponId())
                ? weapon.nextWeaponId()
                : null;
        boolean enhancementAvailable = isSameGradeEnhancementAvailable(weapon, nextWeaponId);
        PlayerSaveData save = userId == null ? null : playerSaveService.getOrCreate(userId);
        String pityKey = weapon.grade().code();
        int pityStack = save == null ? 0 : save.pityStacks().getOrDefault(pityKey, 0);
        double pityBonus = Math.min(MAX_PITY_RATE_BONUS, pityStack * PITY_STACK_RATE_BONUS);
        String protectionItemId = protectionItemIdFor(weapon.grade());
        boolean protectionApplicable = protectionItemId != null;
        boolean protectionAvailable = protectionApplicable
                && save != null
                && save.specialItems().getOrDefault(protectionItemId, 0) > 0;
        boolean effectiveProtection = enhancementAvailable && useProtection && protectionApplicable;
        SpecialItemDefinition rateBoostItem = resolveRateBoostItem(weapon, rateBoostItemId);
        double rateBoostBonus = rateBoostBonus(rateBoostItem);
        // Protection only prevents destruction; it does not change the success rate. 흑옥로 adds its level.
        double forgeBonus = facilityService.enhanceBonus(userId);
        double adjustedSuccessRate = enhancementAvailable
                ? Math.min(1.0, table.successRate() + pityBonus + rateBoostBonus + forgeBonus)
                : 0.0;
        double supportBonus = 0.0;
        if (save != null && enhancementAvailable && supportInstanceIds != null && !supportInstanceIds.isEmpty()) {
            supportBonus = enhanceSupportService.evaluate(weapon, save, supportInstanceIds).bonus();
            adjustedSuccessRate = enhanceSupportService.applyBonus(adjustedSuccessRate, supportBonus);
        }
        long goldCost = enhancementAvailable ? enhanceCostService.findCost(weaponId) : 0L;
        Map<String, Integer> materialCost = enhancementAvailable ? enhanceCostService.findMaterialCost(weaponId) : Map.of();
        List<ResourceRequirement> requiredItems = requiredItems(effectiveProtection, protectionItemId, rateBoostItem, materialCost);
        List<MissingResource> missingResources = missingResources(save, goldCost, requiredItems);
        boolean canAfford = missingResources.isEmpty();
        String failureResult = !enhancementAvailable
                ? "requires_evolution_or_no_next"
                : (effectiveProtection ? "protected_fail" : "fail_destroyed");
        double failChance = enhancementAvailable ? Math.max(0.0, 1.0 - adjustedSuccessRate) : 0.0;
        double formDestroyReduction = save == null ? 0.0
                : formService.form(save.equipped().map(WeaponInstance::form).orElse(WeaponInstance.FORM_BASE)).destroyReduction();
        List<RateComponent> rateBreakdown = enhancementAvailable
                ? List.of(
                        new RateComponent("base", table.successRate()),
                        new RateComponent("pity", pityBonus),
                        new RateComponent("forge", forgeBonus),
                        new RateComponent("boost", rateBoostBonus),
                        new RateComponent("support", adjustedSuccessRate - Math.min(1.0, table.successRate() + pityBonus + rateBoostBonus + forgeBonus)))
                : List.of();
        return new EnhancePreview(
                weapon.id(),
                nextWeaponId,
                table.successRate(),
                adjustedSuccessRate,
                adjustedSuccessRate,
                table.failRate(),
                goldCost,
                requiredItems,
                enhancementAvailable && !effectiveProtection,
                protectionAvailable,
                canAfford,
                missingResources,
                failureResult,
                effectiveProtection,
                enhancementAvailable,
                pityKey,
                pityStack,
                pityBonus,
                supportBonus,
                materialCost,
                rateBreakdown,
                failChance,
                effectiveProtection ? 0.0 : Math.max(0.0, failChance - formDestroyReduction),
                protectionItemId
        );
    }

    @Transactional
    public EnhanceResult attempt(String userId, String weaponId, boolean useProtection) {
        return attempt(userId, weaponId, useProtection, null, null);
    }

    @Transactional
    public EnhanceResult attempt(String userId, String weaponId, boolean useProtection, Double rollOverride) {
        return attempt(userId, weaponId, useProtection, null, rollOverride);
    }

    @Transactional
    public EnhanceResult attempt(String userId, String weaponId, boolean useProtection, String rateBoostItemId) {
        return attempt(userId, weaponId, useProtection, rateBoostItemId, null);
    }

    @Transactional
    public EnhanceResult attempt(String userId, String weaponId, boolean useProtection, String rateBoostItemId, Double rollOverride) {
        return attempt(userId, weaponId, useProtection, rateBoostItemId, List.of(), rollOverride);
    }

    @Transactional
    public EnhanceResult attempt(
            String userId,
            String weaponId,
            boolean useProtection,
            String rateBoostItemId,
            List<Long> supportInstanceIds,
            Double rollOverride
    ) {
        return attempt(userId, weaponId, useProtection, rateBoostItemId, supportInstanceIds, false, rollOverride, null);
    }

    /**
     * @param useSoulKeeper 혼백 보존부: if the sword is destroyed, every option line becomes 검혼 정수 (the charm is
     *                      spent only then). Without it one line is kept at the essence drop chance.
     * @param essenceRoll   test override for the essence drop roll (null: random)
     */
    @Transactional
    public EnhanceResult attempt(
            String userId,
            String weaponId,
            boolean useProtection,
            String rateBoostItemId,
            List<Long> supportInstanceIds,
            boolean useSoulKeeper,
            Double rollOverride,
            Double essenceRoll
    ) {
        WeaponDefinition weapon = weaponCatalogService.findById(weaponId);
        weaponId = weapon.id();
        final String enhancedWeaponId = weaponId;
        EnhanceTableDefinition table = enhanceTableService.findByWeaponId(weaponId);
        PlayerSaveData currentSave = playerSaveService.getOrCreate(userId);
        if (!weaponId.equals(currentSave.currentWeaponId())) {
            throw new IllegalArgumentException("current weapon mismatch: " + currentSave.currentWeaponId());
        }
        String nextWeaponId = resolveNextWeaponId(weapon);
        long goldCost = enhanceCostService.findCost(weaponId);
        Map<String, Integer> materialCost = enhanceCostService.findMaterialCost(weaponId);
        String pityKey = weapon.grade().code();
        int pityStackBefore = currentSave.pityStacks().getOrDefault(pityKey, 0);
        double pityBonus = Math.min(MAX_PITY_RATE_BONUS, pityStackBefore * PITY_STACK_RATE_BONUS);

        SpecialItemDefinition rateBoostItem = resolveRateBoostItem(weapon, rateBoostItemId);
        String protectionItemId = protectionItemIdFor(weapon.grade());
        boolean effectiveProtection = useProtection && protectionItemId != null;
        double rateBonus = pityBonus + facilityService.enhanceBonus(userId);
        if (rateBoostItem != null) {
            rateBonus += rateBoostBonus(rateBoostItem);
        }
        double roll = rollOverride != null ? rollOverride : ThreadLocalRandom.current().nextDouble();
        double successThreshold = Math.min(1.0, table.successRate() + rateBonus);
        EnhanceSupportService.SupportEvaluation support = enhanceSupportService.evaluate(weapon, currentSave, supportInstanceIds);
        successThreshold = enhanceSupportService.applyBonus(successThreshold, support.bonus());
        if (effectiveProtection && currentSave.specialItems().getOrDefault(protectionItemId, 0) <= 0) {
            throw new IllegalArgumentException("not enough protection item: " + protectionItemId);
        }
        if (rateBoostItem != null && currentSave.specialItems().getOrDefault(rateBoostItem.id(), 0) <= 0) {
            throw new IllegalArgumentException("not enough boost item: " + rateBoostItem.id());
        }
        if (useSoulKeeper && currentSave.specialItems().getOrDefault(essenceService.soulKeeperItemId(), 0) <= 0) {
            throw new IllegalArgumentException("not enough special items: " + essenceService.soulKeeperItemId());
        }
        if (playerSaveService.goldOf(currentSave.materials()) < goldCost) {
            throw new IllegalArgumentException("not enough gold");
        }
        for (Map.Entry<String, Integer> cost : materialCost.entrySet()) {
            if (PlayerSaveService.amountOf(currentSave.materials(), cost.getKey()) < cost.getValue()) {
                throw new IllegalArgumentException("not enough materials: " + cost.getKey());
            }
        }

        EnhanceOutcome rolled = roll < successThreshold
                ? EnhanceOutcome.SUCCESS
                : (effectiveProtection ? EnhanceOutcome.PROTECTED_FAIL : EnhanceOutcome.FAIL_DESTROYED);
        // 유물형 (plan/02): destruction −2%p — the first 2%p of failures keep the sword without a ticket.
        String equippedForm = currentSave.equipped().map(WeaponInstance::form).orElse(WeaponInstance.FORM_BASE);
        boolean formSaved = rolled == EnhanceOutcome.FAIL_DESTROYED
                && roll < successThreshold + formService.form(equippedForm).destroyReduction();
        final EnhanceOutcome outcome = formSaved ? EnhanceOutcome.PROTECTED_FAIL : rolled;
        // The next sword's form is rolled once, before the save changes (a retried write does not reroll).
        final String nextForm = outcome == EnhanceOutcome.SUCCESS ? formService.roll(userId, nextWeaponId, "enhance") : null;
        Map<String, Integer> failureRewards = outcome == EnhanceOutcome.SUCCESS
                ? Map.of()
                : failureRewardService.generateRewards(weapon.failureRewardGroup());
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance equipped = save.equipped()
                    .orElseThrow(() -> new IllegalArgumentException("no equipped weapon"));
            // Support swords are consumed whatever the outcome.
            PlayerSaveData base = weaponStorageService.remove(save, support.supportInstanceIds());
            Map<String, Long> materials = playerSaveService.mergeMaterials(
                    playerSaveService.spendGold(base.materials(), goldCost), negate(materialCost));
            materials = playerSaveService.mergeMaterials(materials, failureRewards);
            materials = PlayerSaveService.dropEmpty(materials);
            Map<String, Integer> updatedSpecialItems = effectiveProtection
                    ? removeItemCount(base.specialItems(), protectionItemId, 1)
                    : base.specialItems();
            if (rateBoostItem != null) {
                updatedSpecialItems = removeItemCount(updatedSpecialItems, rateBoostItem.id(), 1);
            }
            base = base.withMaterials(materials).withSpecialItems(updatedSpecialItems);

            if (outcome == EnhanceOutcome.SUCCESS) {
                // The equipped instance becomes the next sword (id and options kept). The previous stage is
                // not kept (2026-12-08 decision). Only the lineage's starter stays: enhancing it leaves a fresh
                // protected starter in storage (one starter per lineage).
                WeaponInstance advanced = equipped.withWeaponId(nextWeaponId)
                        .withForm(nextForm)
                        .withStarter(false);
                PlayerSaveData next = weaponStorageService.replace(base, advanced);
                if (equipped.starter()) {
                    WeaponStorageService.Added added = weaponStorageService.add(next, enhancedWeaponId, "starter");
                    next = weaponStorageService.replace(added.save(), added.instance().withStarter(true));
                }
                return next.withEquipped(advanced.instanceId()).withProgress(
                        playerSaveService.appendUnique(next.unlockedWeaponShop(), nextWeaponId),
                        playerSaveService.appendUnique(next.discoveredWeaponIds(), nextWeaponId),
                        nextWeaponId
                );
            }

            base = base.withPityStacks(playerSaveService.incrementPityStack(base.pityStacks(), pityKey));
            if (outcome == EnhanceOutcome.PROTECTED_FAIL) {
                return base;
            }

            // Destroyed: remove the sword, then equip the grade floor or the best sword of the same lineage.
            PlayerSaveData next = weaponStorageService.remove(base, List.of(equipped.instanceId()));
            String lineage = weapon.lineage();
            if (weapon.grade() != Grade.NORMAL && !weaponStorageService.hasGrade(next.weapons(), lineage, weapon.grade())) {
                String floorWeaponId = weaponCatalogService.findFirstByGrade(lineage, weapon.grade()).id();
                if (next.discoveredWeaponIds().contains(floorWeaponId)) {
                    WeaponStorageService.Added floor = weaponStorageService.add(next, floorWeaponId, "floor");
                    return floor.save().withEquipped(floor.instance().instanceId());
                }
            }
            return weaponStorageService.bestInLineage(next.weapons(), lineage)
                    .map(best -> next.withEquipped(best.instanceId()))
                    .orElse(next);
        });
        List<com.swordforge.application.option.EssenceService.EssenceView> essences = outcome == EnhanceOutcome.FAIL_DESTROYED
                ? essenceService.onDestroyed(userId, currentSave.require(currentSave.equippedInstanceId()), useSoulKeeper,
                        essenceRoll != null ? essenceRoll : ThreadLocalRandom.current().nextDouble(),
                        ThreadLocalRandom.current().nextDouble())
                : List.of();
        boolean soulKeeperUsed = useSoulKeeper && outcome == EnhanceOutcome.FAIL_DESTROYED
                && !currentSave.require(currentSave.equippedInstanceId()).options().isEmpty();
        int pityStackAfter = updated.pityStacks().getOrDefault(pityKey, 0);
        enhanceAttemptRepository.save(new EnhanceAttemptEntity(
                userId,
                weaponId,
                outcome.name().toLowerCase(),
                roll,
                successThreshold,
                effectiveProtection,
                writeDetailsJson(withSupportDetails(Map.of(
                        "beforeWeaponId", currentSave.currentWeaponId(),
                        "afterWeaponId", updated.currentWeaponId(),
                        "pityKey", pityKey,
                        "pityStackBefore", pityStackBefore,
                        "pityStackAfter", pityStackAfter,
                        "pityBonus", pityBonus,
                        "goldCost", goldCost,
                        "remainingGold", playerSaveService.goldOf(updated.materials()),
                        "failureRewards", failureRewards,
                        "rateBoostItemId", rateBoostItem == null ? "" : rateBoostItem.id()
                ), support, currentSave.equippedInstanceId())),
                Instant.now()
        ));
        if (!failureRewards.isEmpty()) {
            rewardLogService.logMaterialRewards(userId, "enhance_attempt", weaponId, failureRewards);
            economyLogService.logMaterialDeltas(
                    userId,
                    "enhance_failure_reward",
                    weaponId,
                    failureRewards,
                    updated.materials(),
                    Map.of("weaponId", weaponId, "outcome", outcome.name().toLowerCase())
            );
        }
        economyLogService.logMaterialDeltas(
                userId,
                "enhance_cost",
                weaponId,
                costDeltas(goldCost, materialCost),
                updated.materials(),
                Map.of("weaponId", weaponId, "outcome", outcome.name().toLowerCase())
        );
        EnhancePreview nextPreview = nextPreviewFor(userId, updated.currentWeaponId());
        boolean canRetry = nextPreview != null && nextPreview.enhancementAvailable() && nextPreview.canAfford();

        return new EnhanceResult(
                userId,
                currentSave.equippedInstanceId(),
                weaponId,
                outcome,
                roll,
                successThreshold,
                outcome == EnhanceOutcome.SUCCESS ? nextWeaponId : null,
                effectiveProtection,
                failureRewards,
                rateBoostItem == null ? null : rateBoostItem.id(),
                goldCost,
                playerSaveService.goldOf(updated.materials()),
                updated.currentWeaponId(),
                updated.currentWeaponId(),
                updated.materials(),
                nextPreview,
                canRetry,
                nextPreview == null ? List.of() : nextPreview.missingResources(),
                pityKey,
                pityStackBefore,
                pityStackAfter,
                pityBonus,
                support.supportInstanceIds(),
                support.bonus(),
                updated.equipped().orElse(null),
                essences,
                soulKeeperUsed
        );
    }

    /**
     * The weapon id to enhance. With an instance id it must be the equipped sword; otherwise the
     * legacy weapon id is used as given (attempt() checks it against the equipped sword).
     */
    public String resolveWeaponId(String userId, Long instanceId, String weaponId) {
        if (instanceId == null) {
            if (weaponId == null || weaponId.isBlank()) {
                throw new IllegalArgumentException("instanceId or weaponId is required");
            }
            return weaponId;
        }
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        if (save.equippedInstanceId() != instanceId) {
            throw new IllegalArgumentException("only the equipped weapon can be enhanced: " + instanceId);
        }
        return save.currentWeaponId();
    }

    private Map<String, Object> withSupportDetails(
            Map<String, ?> details,
            EnhanceSupportService.SupportEvaluation support,
            long instanceId
    ) {
        Map<String, Object> merged = new LinkedHashMap<>(details);
        merged.put("instanceId", instanceId);
        merged.put("supportInstanceIds", support.supportInstanceIds());
        merged.put("supportBonus", support.bonus());
        return merged;
    }

    public static String protectionItemIdFor(Grade grade) {
        return switch (grade) {
            case NORMAL -> "basic_protection_ticket";
            case RARE -> "middle_protection_ticket";
            case EPIC -> "advanced_protection_ticket";
            case LEGENDARY -> "legendary_protection_ticket";
        };
    }

    private boolean isSameGradeEnhancementAvailable(WeaponDefinition weapon, String nextWeaponId) {
        if (nextWeaponId == null) {
            return false;
        }
        return weaponCatalogService.findById(nextWeaponId).grade() == weapon.grade();
    }

    private double rateBoostBonus(SpecialItemDefinition rateBoostItem) {
        if (rateBoostItem == null) {
            return 0.0;
        }
        return switch (rateBoostItem.effect()) {
            case "enhance_rate_plus_5" -> 0.05;
            case "enhance_rate_plus_10" -> 0.10;
            default -> throw new IllegalArgumentException("item cannot be used for enhancement boost: " + rateBoostItem.id());
        };
    }

    private SpecialItemDefinition resolveRateBoostItem(WeaponDefinition weapon, String rateBoostItemId) {
        if (rateBoostItemId == null || rateBoostItemId.isBlank()) {
            return null;
        }
        return specialItemCatalogService.findById(rateBoostItemId);
    }

    private List<ResourceRequirement> requiredItems(
            boolean effectiveProtection,
            String protectionItemId,
            SpecialItemDefinition rateBoostItem,
            Map<String, Integer> materialCost
    ) {
        List<ResourceRequirement> requiredItems = new ArrayList<>();
        for (Map.Entry<String, Integer> cost : materialCost.entrySet()) {
            requiredItems.add(new ResourceRequirement("material", cost.getKey(), cost.getValue()));
        }
        if (effectiveProtection && protectionItemId != null) {
            requiredItems.add(new ResourceRequirement("special_item", protectionItemId, 1));
        }
        if (rateBoostItem != null) {
            requiredItems.add(new ResourceRequirement("special_item", rateBoostItem.id(), 1));
        }
        return List.copyOf(requiredItems);
    }

    private List<MissingResource> missingResources(
            PlayerSaveData save,
            long goldCost,
            List<ResourceRequirement> requiredItems
    ) {
        if (save == null) {
            return List.of();
        }
        List<MissingResource> missingResources = new ArrayList<>();
        long ownedGold = playerSaveService.goldOf(save.materials());
        if (ownedGold < goldCost) {
            missingResources.add(new MissingResource(
                    "material",
                    PlayerSaveService.GOLD_MATERIAL_ID,
                    goldCost,
                    ownedGold,
                    goldCost - ownedGold
            ));
        }
        for (ResourceRequirement requiredItem : requiredItems) {
            long owned = switch (requiredItem.resourceKind()) {
                case "special_item" -> save.specialItems().getOrDefault(requiredItem.resourceId(), 0);
                case "material" -> PlayerSaveService.amountOf(save.materials(), requiredItem.resourceId());
                default -> 0L;
            };
            if (owned < requiredItem.amount()) {
                missingResources.add(new MissingResource(
                        requiredItem.resourceKind(),
                        requiredItem.resourceId(),
                        requiredItem.amount(),
                        owned,
                        requiredItem.amount() - owned
                ));
            }
        }
        return List.copyOf(missingResources);
    }

    private EnhancePreview nextPreviewFor(String userId, String weaponId) {
        WeaponDefinition weapon = weaponCatalogService.findById(weaponId);
        String nextWeaponId = weapon.nextWeaponId();
        if (nextWeaponId == null || !weaponCatalogService.exists(nextWeaponId)) {
            return null;
        }
        if (weaponCatalogService.findById(nextWeaponId).grade() != weapon.grade()) {
            return null;
        }
        return preview(userId, weaponId, false, null);
    }

    private Map<String, Integer> removeItemCount(Map<String, Integer> inventory, String itemId, int amount) {
        if (amount <= 0) {
            return Map.copyOf(inventory);
        }
        Map<String, Integer> updated = new java.util.LinkedHashMap<>(inventory);
        int current = updated.getOrDefault(itemId, 0);
        if (current < amount) {
            throw new IllegalArgumentException("not enough special items: " + itemId);
        }
        int next = current - amount;
        if (next <= 0) {
            updated.remove(itemId);
        } else {
            updated.put(itemId, next);
        }
        return Map.copyOf(updated);
    }

    private String resolveNextWeaponId(WeaponDefinition weapon) {
        String nextWeaponId = weapon.nextWeaponId();
        if (nextWeaponId == null || !weaponCatalogService.exists(nextWeaponId)) {
            throw new IllegalArgumentException("weapon requires evolution or has no next stage: " + weapon.id());
        }
        WeaponDefinition nextWeapon = weaponCatalogService.findById(nextWeaponId);
        if (nextWeapon.grade() != weapon.grade()) {
            throw new IllegalArgumentException("grade upgrade requires evolution: " + weapon.id());
        }
        return nextWeaponId;
    }

    private static Map<String, Long> costDeltas(long goldCost, Map<String, Integer> materialCost) {
        Map<String, Long> deltas = new LinkedHashMap<>(PlayerSaveData.longs(negate(materialCost)));
        deltas.put(PlayerSaveService.GOLD_MATERIAL_ID, -goldCost);
        return deltas;
    }

    private static Map<String, Integer> negate(Map<String, Integer> values) {
        Map<String, Integer> negated = new LinkedHashMap<>();
        values.forEach((key, value) -> negated.put(key, -value));
        return negated;
    }

    private String writeDetailsJson(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(new LinkedHashMap<>(value));
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to serialize enhance log details", ex);
        }
    }

    public record EnhancePreview(
            String weaponId,
            String nextWeaponId,
            double baseSuccessRate,
            double successRate,
            double adjustedSuccessRate,
            double failRate,
            long goldCost,
            List<ResourceRequirement> requiredItems,
            boolean canBreak,
            boolean useProtectionAvailable,
            boolean canAfford,
            List<MissingResource> missingResources,
            String failureResult,
            boolean protectedAttempt,
            boolean enhancementAvailable,
            String pityKey,
            int pityStack,
            double pityBonus,
            double supportBonus,
            Map<String, Integer> materialCost,
            // Parts of adjustedSuccessRate, in display order: base, pity, forge, boost, support.
            List<RateComponent> rateBreakdown,
            // 1 - adjustedSuccessRate. A failure always destroys the sword unless protection is used.
            double failChance,
            // failChance without protection, 0 with it.
            double destroyChance,
            String protectionItemId
    ) {
    }

    public record RateComponent(String key, double value) {
    }

    public record EnhanceResult(
            String userId,
            long instanceId,
            String weaponId,
            EnhanceOutcome outcome,
            double roll,
            double successThreshold,
            String nextWeaponId,
            boolean protectionUsed,
            Map<String, Integer> failureRewards,
            String rateBoostItemId,
            long goldCost,
            long remainingGold,
            String currentWeaponId,
            String equippedWeaponId,
            Map<String, Long> remainingMaterials,
            EnhancePreview nextPreview,
            boolean canRetry,
            List<MissingResource> missingResources,
            String pityKey,
            int pityStackBefore,
            int pityStackAfter,
            double pityBonus,
            List<Long> supportInstanceIds,
            double supportBonus,
            // The equipped sword after the attempt.
            WeaponInstance weapon,
            // 검혼 정수 kept from a destroyed sword, and whether 혼백 보존부 was spent.
            List<com.swordforge.application.option.EssenceService.EssenceView> essences,
            boolean soulKeeperUsed
    ) {
    }

    public record ResourceRequirement(
            String resourceKind,
            String resourceId,
            int amount
    ) {
    }

    public record MissingResource(
            String resourceKind,
            String resourceId,
            long requiredAmount,
            long ownedAmount,
            long missingAmount
    ) {
    }
}
