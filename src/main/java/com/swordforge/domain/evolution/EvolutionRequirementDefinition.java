package com.swordforge.domain.evolution;

import java.util.Map;

/**
 * Evolution template from data/evolution_requirements.json, keyed by slot.
 * requiredWeapons keys use {lineage} (the evolving sword's lineage) and {gate} (the next lineage in the
 * jade -> ember -> thunder -> jade cycle). The evolving sword itself is not listed.
 * A key ending in _or_higher accepts any stage at or above it in the same grade.
 */
public record EvolutionRequirementDefinition(
        String fromSlotId,
        String toGrade,
        Map<String, Integer> requiredWeapons,
        Map<String, Integer> requiredMaterials
) {
}
