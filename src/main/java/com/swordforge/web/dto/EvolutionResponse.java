package com.swordforge.web.dto;

import com.swordforge.application.evolution.EvolutionService;

import java.util.Map;

public record EvolutionResponse(
        String userId,
        long instanceId,
        String fromWeaponId,
        String toWeaponId,
        Map<String, Integer> consumedWeapons,
        java.util.List<Long> consumedInstanceIds,
        Map<String, Integer> consumedMaterials,
        String equippedWeaponId
) {
    public static EvolutionResponse from(EvolutionService.EvolutionResult result) {
        return new EvolutionResponse(
                result.userId(),
                result.instanceId(),
                result.fromWeaponId(),
                result.toWeaponId(),
                result.consumedWeapons(),
                result.consumedInstanceIds(),
                result.consumedMaterials(),
                result.equippedWeaponId()
        );
    }
}

