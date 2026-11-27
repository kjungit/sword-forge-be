package com.swordforge.domain.weapon;

import java.util.Map;

/** One sword lineage from data/lineages.json: names per slot, unlock item and the lineage whose gate sword it needs. */
public record LineageDefinition(
        String id,
        String nameKo,
        String nameEn,
        String unlockItemId,
        String gateLineage,
        Map<String, SwordName> swords
) {
    public record SwordName(String nameKo, String nameEn, String description) {
    }
}
