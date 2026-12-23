package com.swordforge.domain.enhance;

import java.util.Map;

/** Enhancement fee for a slot: gold plus optional materials (grade material, consumed whatever the outcome). */
public record EnhanceCostDefinition(
        String weaponId,
        long goldCost,
        Map<String, Integer> materials
) {
    public EnhanceCostDefinition {
        materials = materials == null ? Map.of() : Map.copyOf(materials);
    }
}
