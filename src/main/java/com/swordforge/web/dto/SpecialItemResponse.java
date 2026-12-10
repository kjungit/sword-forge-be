package com.swordforge.web.dto;

import com.swordforge.domain.item.SpecialItemDefinition;

public record SpecialItemResponse(
        String id,
        String nameKo,
        String scope,
        String effect,
        String description,
        // Shop price in gold for this player; null when not sold (or no userId for a sword-based price).
        Long goldPrice,
        // Set when the price is the equipped sword's enhance cost × this.
        Double enhanceCostMultiplier,
        // Purchases per day (05:00 KST), null for no limit; boughtToday is set with userId.
        Integer dailyLimit,
        Long boughtToday
) {
    public static SpecialItemResponse from(SpecialItemDefinition definition, Long goldPrice, Double enhanceCostMultiplier,
                                           Integer dailyLimit, Long boughtToday) {
        return new SpecialItemResponse(
                definition.id(),
                definition.nameKo(),
                definition.scope(),
                definition.effect(),
                definition.description(),
                goldPrice,
                enhanceCostMultiplier,
                dailyLimit,
                boughtToday
        );
    }
}

