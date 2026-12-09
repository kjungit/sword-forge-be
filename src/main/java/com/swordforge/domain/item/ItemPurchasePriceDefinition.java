package com.swordforge.domain.item;

/**
 * Shop price of an item (data/item_purchase_prices.json, 2026-12-09 draft). Exactly one of: a fixed gold price
 * (grade-bound items: protection tickets, refine scrolls), or a multiple of the equipped sword's enhance cost
 * (items any grade can use, so the price follows the player's growth). dailyLimit caps purchases per day.
 */
public record ItemPurchasePriceDefinition(
        String itemId,
        Long goldPrice,
        Double enhanceCostMultiplier,
        Integer dailyLimit
) {
}
