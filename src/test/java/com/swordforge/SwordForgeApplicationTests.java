package com.swordforge;

import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.item.ItemPurchasePriceService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.shop.WeaponPurchaseCostService;
import com.swordforge.application.shop.WeaponSalePriceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SwordForgeApplicationTests {

    @Autowired
    private WeaponCatalogService weaponCatalogService;

    @Autowired
    private WeaponPurchaseCostService weaponPurchaseCostService;

    @Autowired
    private WeaponSalePriceService weaponSalePriceService;

    @Autowired
    private EnhanceCostService enhanceCostService;

    @Autowired
    private ItemPurchasePriceService itemPurchasePriceService;

    @Test
    void contextLoads() {
    }

    @Test
    void loadsWeaponCatalog() {
        Assertions.assertEquals(81, weaponCatalogService.findAll().size());
        Assertions.assertEquals(27, weaponCatalogService.findAllSlots().size());
        Assertions.assertEquals("jade_normal_01", weaponCatalogService.findAll().get(0).id());
    }

    @Test
    void loadsPurchaseCosts() {
        Assertions.assertEquals(4, weaponPurchaseCostService.findCost("jade_rare_03").get("blue_black_jade_fragment"));
    }

    @Test
    void loadsGoldEconomyPrices() {
        // plan/08 table: normal_01..09 + rare_01..02 enhance gold; the table price (74만) is above 2x invested
        Assertions.assertEquals(320_590, weaponSalePriceService.investedGoldFor("jade_rare_03"));
        Assertions.assertEquals(740_000, weaponSalePriceService.findPrice("jade_rare_03"));
        Assertions.assertTrue(weaponSalePriceService.findPrice("jade_rare_03") >= weaponSalePriceService.investedGoldFor("jade_rare_03") * 2);
        Assertions.assertEquals(50_000, enhanceCostService.findCost("jade_normal_10"));
        // legendary gold is past the int range
        Assertions.assertEquals(1_000_000_000_000L, enhanceCostService.findCost("jade_legendary_04"));
        // 2026-12-09 draft: grade-bound items are fixed, the boosts follow the equipped sword's enhance cost
        Assertions.assertEquals(1_500, itemPurchasePriceService.findPrice("basic_protection_ticket", null));
        Assertions.assertEquals(50, itemPurchasePriceService.findPrice("enhance_rate_boost_5", "jade_normal_01"));        // 100 x 0.5
        Assertions.assertEquals(1_920_000, itemPurchasePriceService.findPrice("enhance_rate_boost_10", "jade_rare_06"));  // 1,600,000 x 1.2
        Assertions.assertThrows(IllegalArgumentException.class, () -> itemPurchasePriceService.findPrice("awakening_scroll", "jade_normal_01"));
    }
}
