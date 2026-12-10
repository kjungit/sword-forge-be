package com.swordforge;

import com.swordforge.application.economy.EconomyScaleService;
import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** economy.json pace (2026-12-11): the gold scale along the 27 slots. */
@SpringBootTest
class EconomyScaleTests {

    @Autowired private EconomyScaleService economyScaleService;
    @Autowired private WeaponCatalogService weaponCatalogService;
    @Autowired private EnhanceCostService enhanceCostService;

    @Test
    void normalSwordsKeepThePlanPaceAndLaterOnesSlowDown() {
        Assertions.assertEquals(1.0, economyScaleService.scale("jade_normal_10"));
        Assertions.assertTrue(economyScaleService.scale("jade_rare_01") < 1.0);
        // target seconds per enhance at the anchors: epic 1 → 2 h, legendary 1 → 12 h
        Assertions.assertEquals(7200, enhanceCostService.findCost("epic_01") / (28000 * economyScaleService.scale("epic_01")), 1);
        Assertions.assertEquals(43200, enhanceCostService.findCost("legendary_01") / (2_000_000 * economyScaleService.scale("legendary_01")), 1);
        // lineages share the slot's scale
        Assertions.assertEquals(economyScaleService.scale("jade_epic_03"), economyScaleService.scale("thunder_epic_03"));
        Assertions.assertEquals(500, economyScaleService.scaleGold(500, "jade_normal_01"));
    }

    @Test
    void incomePerSecondNeverDropsAlongTheSlotsAndTheScaleNeverRises() {
        double previousIncome = 0;
        double previousScale = 1;
        for (WeaponDefinition slot : weaponCatalogService.findAllSlots()) {
            double scale = economyScaleService.scale(slot.id());
            double income = slot.attackPower() * scale;
            Assertions.assertTrue(income >= previousIncome, slot.id() + " income " + income + " < " + previousIncome);
            Assertions.assertTrue(scale <= previousScale + 1e-12, slot.id() + " scale rises");
            previousIncome = income;
            previousScale = scale;
        }
    }
}
