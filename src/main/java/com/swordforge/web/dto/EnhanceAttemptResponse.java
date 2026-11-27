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
        int goldCost,
        int remainingGold,
        String currentWeaponId,
        String equippedWeaponId,
        Map<String, Integer> remainingMaterials,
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
        com.swordforge.domain.weapon.WeaponInstance remnant,
        Map<String, Integer> remnantDismantled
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
                result.remnant(),
                result.remnantDismantled()
        );
    }
}
