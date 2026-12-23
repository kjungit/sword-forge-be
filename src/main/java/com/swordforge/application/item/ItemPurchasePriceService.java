package com.swordforge.application.item;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.domain.item.ItemPurchasePriceDefinition;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ItemPurchasePriceService {

    private static final TypeReference<List<ItemPurchasePriceDefinition>> PRICE_LIST_TYPE = new TypeReference<>() {};

    private final ObjectMapper objectMapper;
    private final com.swordforge.application.enhance.EnhanceCostService enhanceCostService;
    private Map<String, ItemPurchasePriceDefinition> byItemId = Map.of();

    public ItemPurchasePriceService(ObjectMapper objectMapper,
                                    com.swordforge.application.enhance.EnhanceCostService enhanceCostService) {
        this.objectMapper = objectMapper;
        this.enhanceCostService = enhanceCostService;
    }

    @PostConstruct
    void loadItemPrices() {
        try (InputStream inputStream = new ClassPathResource("data/item_purchase_prices.json").getInputStream()) {
            List<ItemPurchasePriceDefinition> definitions = objectMapper.readValue(inputStream, PRICE_LIST_TYPE);
            LinkedHashMap<String, ItemPurchasePriceDefinition> indexed = new LinkedHashMap<>();
            for (ItemPurchasePriceDefinition definition : definitions) {
                if (indexed.containsKey(definition.itemId())) {
                    throw new IllegalStateException("duplicate item purchase price id: " + definition.itemId());
                }
                if ((definition.goldPrice() == null) == (definition.enhanceCostMultiplier() == null)) {
                    throw new IllegalStateException("item price needs goldPrice or enhanceCostMultiplier: " + definition.itemId());
                }
                indexed.put(definition.itemId(), definition);
            }
            byItemId = Map.copyOf(indexed);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load item purchase prices", ex);
        }
    }

    /** The price row, or null when the item is not sold for gold. */
    public ItemPurchasePriceDefinition definitionOrNull(String itemId) {
        return byItemId.get(itemId);
    }

    /**
     * Gold price for a player whose equipped sword is {@code equippedWeaponId} (null: fixed prices only),
     * or null when not sold (or the price follows a sword and none is given).
     */
    public Long priceOrNull(String itemId, String equippedWeaponId) {
        ItemPurchasePriceDefinition definition = byItemId.get(itemId);
        if (definition == null) {
            return null;
        }
        if (definition.goldPrice() != null) {
            return definition.goldPrice();
        }
        if (equippedWeaponId == null) {
            return null;
        }
        long cost = enhanceCostService.findCost(equippedWeaponId);
        return Math.max(1L, (long) Math.floor(cost * definition.enhanceCostMultiplier()));
    }

    public long findPrice(String itemId, String equippedWeaponId) {
        Long price = priceOrNull(itemId, equippedWeaponId);
        if (price == null) {
            throw new IllegalArgumentException("item is not sold for gold: " + itemId);
        }
        return price;
    }
}
