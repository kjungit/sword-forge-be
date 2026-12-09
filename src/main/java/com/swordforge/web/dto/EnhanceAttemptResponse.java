package com.swordforge.web.dto;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.domain.enhance.EnhanceOutcome;

import java.util.Map;

public record EnhanceAttemptResponse(
        String userId,
        long instanceId,
        String weaponId,
        String outcome,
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
        EnhanceService.EnhancePreview nextPreview,
        boolean canRetry,
        java.util.List<EnhanceService.MissingResource> missingResources,
        String pityKey,
        int pityStackBefore,
        int pityStackAfter,
        double pityBonus,
        java.util.List<Long> supportInstanceIds,
        double supportBonus,
        com.swordforge.domain.weapon.WeaponInstance weapon,
        // 검혼 정수 kept when the sword was destroyed; soulKeeperUsed when 혼백 보존부 was spent.
        java.util.List<com.swordforge.application.option.EssenceService.EssenceView> essences,
        boolean soulKeeperUsed
) {
    public static EnhanceAttemptResponse from(EnhanceService.EnhanceResult result) {
        EnhanceOutcome outcome = result.outcome();
        return new EnhanceAttemptResponse(
                result.userId(),
                result.instanceId(),
                result.weaponId(),
                outcome.name().toLowerCase(),
                result.roll(),
                result.successThreshold(),
                result.nextWeaponId(),
                result.protectionUsed(),
                result.failureRewards(),
                result.rateBoostItemId(),
                result.goldCost(),
                result.remainingGold(),
                result.currentWeaponId(),
                result.equippedWeaponId(),
                result.remainingMaterials(),
                result.nextPreview(),
                result.canRetry(),
                result.missingResources(),
                result.pityKey(),
                result.pityStackBefore(),
                result.pityStackAfter(),
                result.pityBonus(),
                result.supportInstanceIds(),
                result.supportBonus(),
                result.weapon(),
                result.essences(),
                result.soulKeeperUsed()
        );
    }
}
