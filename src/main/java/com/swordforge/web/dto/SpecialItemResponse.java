package com.swordforge.web.dto;

import com.swordforge.domain.item.SpecialItemDefinition;

public record SpecialItemResponse(
        String id,
        String nameKo,
        String scope,
        String effect,
        String description,
        // Shop price in gold; null when the item is not sold for gold.
        Integer goldPrice
) {
    public static SpecialItemResponse from(SpecialItemDefinition definition, Integer goldPrice) {
        return new SpecialItemResponse(
                definition.id(),
                definition.nameKo(),
                definition.scope(),
                definition.effect(),
                definition.description(),
                goldPrice
        );
    }
}

