package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.evolution.EvolutionService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponDismantleService;
import com.swordforge.domain.save.PlayerSaveData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Server changes made for the Unity transition (see .docs/unity-transition/SERVER_CHANGES.md):
 * 404 for unknown routes, safer evolution material consumption, specific evolution swords,
 * weapon dismantling and enhancement support swords.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TransitionServerChangesTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private EvolutionService evolutionService;

    @Autowired
    private WeaponDismantleService weaponDismantleService;

    @Autowired
    private EnhanceService enhanceService;

    @Test
    void unknownRouteReturns404InsteadOf500() throws Exception {
        mockMvc.perform(get("/api/v1/route-that-does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void itemCatalogCarriesTheShopGoldPrice() throws Exception {
        // 2026-12-09 draft: grade-bound tickets are fixed, boosts follow the equipped sword's enhance cost
        mockMvc.perform(get("/api/v1/items/basic_protection_ticket"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goldPrice").value(1500))
                .andExpect(jsonPath("$.data.dailyLimit").value(10));
        mockMvc.perform(get("/api/v1/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == 'enhance_rate_boost_10')].enhanceCostMultiplier").value(1.2));
        playerSaveService.getOrCreate("item-price-user");
        mockMvc.perform(get("/api/v1/items").param("userId", "item-price-user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == 'enhance_rate_boost_10')].goldPrice").value(120))
                .andExpect(jsonPath("$.data[?(@.id == 'enhance_rate_boost_10')].boughtToday").value(0));
    }

    @Test
    void materialCatalogListsEveryMaterialWithSourcesAndUses() throws Exception {
        mockMvc.perform(get("/api/v1/materials"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(11))
                .andExpect(jsonPath("$.data[?(@.id == 'cold_ember_powder')].nameKo").value("식은 잿불가루"))
                .andExpect(jsonPath("$.data[?(@.id == 'cold_ember_powder')].uses[0]").value("일반 → 레어 진화"));
        mockMvc.perform(get("/api/v1/materials/not_a_material"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void evolutionUsesLowestQualifyingStageFirst() {
        String userId = "transition-evo-lowest";
        saveWith(userId, "jade_normal_10", evolutionMaterials(),
                Map.of("jade_normal_01", 1, "jade_normal_05", 1, "jade_normal_06", 1, "jade_normal_09", 1, "jade_normal_10", 1), List.of());

        evolutionService.evolve(userId);

        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertFalse(inventory.containsKey("jade_normal_05"));
        Assertions.assertFalse(inventory.containsKey("jade_normal_06"));
        Assertions.assertEquals(1, inventory.get("jade_normal_09"));
        Assertions.assertFalse(inventory.containsKey("jade_normal_10"));
        Assertions.assertEquals(1, inventory.get("jade_rare_01"));
    }

    @Test
    void evolutionNeverConsumesTheEvolvingWeaponAsMaterial() {
        String userId = "transition-evo-reserve";
        // Before the fix, normal_10 itself counted as "jade_normal_05 or higher" and evolution passed with one sword short.
        saveWith(userId, "jade_normal_10", evolutionMaterials(),
                Map.of("jade_normal_01", 1, "jade_normal_05", 1, "jade_normal_10", 1), List.of());

        // The checklist counts spare swords only, so the equipped normal_10 does not count: 1 of 2.
        EvolutionService.EvolutionPreview preview = evolutionService.preview(userId, "jade_normal_10");
        Assertions.assertTrue(preview.recommendedInstanceIds().isEmpty());
        Assertions.assertTrue(preview.checklist().contains(
                new EvolutionService.RequirementStatus("weapon", "jade_normal_05_or_higher", 2, 1)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> evolutionService.evolve(userId));
        Assertions.assertEquals("jade_normal_10", playerSaveService.getOrCreate(userId).currentWeaponId());
    }

    @Test
    void evolutionSkipsLockedWeapons() {
        String userId = "transition-evo-locked";
        saveWith(userId, "jade_normal_10", evolutionMaterials(),
                Map.of("jade_normal_01", 1, "jade_normal_05", 1, "jade_normal_06", 1, "jade_normal_08", 1, "jade_normal_10", 1),
                List.of("jade_normal_06"));

        evolutionService.evolve(userId);

        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertEquals(1, inventory.get("jade_normal_06"));
        Assertions.assertFalse(inventory.containsKey("jade_normal_05"));
        Assertions.assertFalse(inventory.containsKey("jade_normal_08"));
    }

    @Test
    void rareToEpicEvolutionNeedsSpecificSwords() {
        String userId = "transition-evo-rare";
        Map<String, Integer> materials = Map.of("evolution_fixed_stone", 2, "grudge_iron_dust", 10);
        saveWith(userId, "jade_rare_08", materials, Map.of("jade_normal_01", 1, "jade_rare_07", 2, "jade_rare_08", 1), List.of());
        Assertions.assertThrows(IllegalArgumentException.class, () -> evolutionService.evolve(userId));

        saveWith(userId, "jade_rare_08", materials,
                Map.of("jade_normal_01", 1, "jade_rare_05", 1, "jade_rare_06", 1, "jade_rare_08", 1), List.of());
        evolutionService.evolve(userId);
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals("jade_epic_01", updated.currentWeaponId());
        Assertions.assertFalse(updated.weaponInventory().containsKey("jade_rare_05"));
        Assertions.assertFalse(updated.weaponInventory().containsKey("jade_rare_06"));
    }

    @Test
    void dismantleGivesTheMaximumFailureReward() {
        String userId = "transition-dismantle";
        saveWith(userId, "jade_normal_01", Map.of("gold", 100), Map.of("jade_normal_01", 1, "jade_normal_03", 2), List.of());

        WeaponDismantleService.DismantleResult result =
                weaponDismantleService.dismantle(userId, Map.of("jade_normal_03", 2));

        // normal_03 uses group normal_mid: cracked_iron_piece 3..6, cold_ember_powder 0..1
        Assertions.assertEquals(12, result.gainedMaterials().get("cracked_iron_piece"));
        Assertions.assertEquals(2, result.gainedMaterials().get("cold_ember_powder"));
        Assertions.assertFalse(result.weaponInventory().containsKey("jade_normal_03"));
        Assertions.assertEquals(12, result.remainingMaterials().get("cracked_iron_piece"));
    }

    @Test
    void dismantleRejectsLockedStarterAndEquippedCopy() {
        String userId = "transition-dismantle-guard";
        saveWith(userId, "jade_normal_04", Map.of("gold", 100),
                Map.of("jade_normal_01", 1, "jade_normal_03", 1, "jade_normal_04", 1), List.of("jade_normal_03"));

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("jade_normal_03", 1)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("jade_normal_01", 1)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("jade_normal_04", 1)));
    }

    @Test
    void supportSwordsRaiseTheThresholdAndAreConsumedOnFailure() {
        String userId = "transition-support";
        saveWith(userId, "jade_rare_01", Map.of("gold", 1_000_000, "blue_black_jade_fragment", 5),
                Map.of("jade_normal_01", 1, "jade_normal_10", 1, "jade_rare_01", 1, "jade_rare_06", 1), List.of());

        EnhanceService.EnhanceResult result = enhanceService.attempt(
                userId, "jade_rare_01", false, null,
                List.of(idOf(userId, "jade_rare_06"), idOf(userId, "jade_normal_10")), 0.99);

        // base 0.82 + 흑옥로 Lv 1 0.2%p + 2 support swords x 2%p (same grade and one grade lower both count)
        Assertions.assertEquals(0.862, result.successThreshold(), 0.0001);
        Assertions.assertEquals(0.04, result.supportBonus(), 0.0001);
        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertFalse(inventory.containsKey("jade_rare_06"));
        Assertions.assertFalse(inventory.containsKey("jade_normal_10"));
    }

    @Test
    void supportBonusIsCappedAndValidated() {
        String userId = "transition-support-cap";
        saveWith(userId, "jade_rare_01", Map.of("gold", 1000),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1, "jade_rare_08", 4), List.of());

        List<Long> rare08 = idsOf(userId, "jade_rare_08");
        EnhanceService.EnhancePreview preview =
                enhanceService.preview(userId, "jade_rare_01", false, null, rare08.subList(0, 3));
        Assertions.assertEquals(0.06, preview.supportBonus(), 0.0001);
        Assertions.assertEquals(0.882, preview.adjustedSuccessRate(), 0.0001);   // 0.82 + 흑옥로 Lv 1 + 6%p

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.preview(userId, "jade_rare_01", false, null, rare08));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.preview(userId, "jade_rare_01", false, null, List.of(idOf(userId, "jade_normal_01"))));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.preview(userId, "jade_rare_01", false, null, List.of(idOf(userId, "jade_rare_01"))));
    }

    @Test
    void previewBreaksDownTheRateAndEnhanceConsumesMaterials() {
        String userId = "transition-breakdown";
        // enough gold for normal_07 (6,300) and normal_08 (13,000), so only the material runs short
        saveWith(userId, "jade_normal_07", Map.of("gold", 100_000, "cracked_iron_piece", 4),
                Map.of("jade_normal_01", 1, "jade_normal_07", 1, "jade_normal_05", 1), List.of());
        playerSaveService.upsert(playerSaveService.getOrCreate(userId).withPityStacks(Map.of("normal", 2)));

        EnhanceService.EnhancePreview preview = enhanceService.preview(
                userId, "jade_normal_07", false, null, List.of(idOf(userId, "jade_normal_05")));
        double sum = preview.rateBreakdown().stream().mapToDouble(EnhanceService.RateComponent::value).sum();
        Assertions.assertEquals(preview.adjustedSuccessRate(), sum, 0.0001);
        Assertions.assertEquals(List.of("base", "pity", "forge", "boost", "support"),
                preview.rateBreakdown().stream().map(EnhanceService.RateComponent::key).toList());
        Assertions.assertEquals(0.04, preview.pityBonus(), 0.0001);
        Assertions.assertEquals(1.0 - preview.adjustedSuccessRate(), preview.destroyChance(), 0.0001);
        Assertions.assertEquals(Map.of("cracked_iron_piece", 3), preview.materialCost());

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_normal_07", false, null, 0.0);
        Assertions.assertEquals(1L, result.remainingMaterials().get("cracked_iron_piece"));

        // Not enough material for the next attempt (normal_08 also costs 3).
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.attempt(userId, "jade_normal_08", false, null, 0.0));
    }

    @Test
    void legendaryEvolutionNeedsTheNextLineageGateSword() {
        String userId = "transition-evo-gate";
        Map<String, Integer> materials = Map.of("black_jade_heart", 1, "evolution_fixed_stone", 1, "abyss_trace", 8);
        saveWith(userId, "jade_epic_05", materials,
                Map.of("jade_normal_01", 1, "jade_epic_04", 1, "jade_epic_05", 1, "jade_rare_08", 1), List.of());
        // jade needs ember's gate opener (ember_rare_08), not its own rare_08
        Assertions.assertThrows(IllegalArgumentException.class, () -> evolutionService.evolve(userId));

        saveWith(userId, "jade_epic_05", materials,
                Map.of("jade_normal_01", 1, "jade_epic_04", 1, "jade_epic_05", 1, "ember_rare_08", 1), List.of());
        EvolutionService.EvolutionPreview preview = evolutionService.preview(userId, "jade_epic_05");
        Assertions.assertEquals(2, preview.recommendedInstanceIds().size());
        Assertions.assertTrue(preview.checklist().contains(new EvolutionService.RequirementStatus("weapon", "ember_rare_08", 1, 1)));
        Assertions.assertTrue(preview.checklist().contains(new EvolutionService.RequirementStatus("material", "abyss_trace", 8, 8)));

        EvolutionService.EvolutionResult result = evolutionService.evolve(userId);
        Assertions.assertEquals("jade_legendary_01", result.toWeaponId());
        Assertions.assertEquals(Map.of("jade_epic_04", 1, "ember_rare_08", 1), result.consumedWeapons());
    }

    private long idOf(String userId, String weaponId) {
        return idsOf(userId, weaponId).get(0);
    }

    private List<Long> idsOf(String userId, String weaponId) {
        return playerSaveService.getOrCreate(userId).weapons().stream()
                .filter(weapon -> weapon.weaponId().equals(weaponId))
                .map(com.swordforge.domain.weapon.WeaponInstance::instanceId)
                .toList();
    }

    private Map<String, Integer> evolutionMaterials() {
        return Map.of("evolution_fixed_stone", 2, "cold_ember_powder", 20);
    }

    private void saveWith(
            String userId,
            String currentWeaponId,
            Map<String, Integer> materials,
            Map<String, Integer> inventory,
            List<String> lockedWeaponIds
    ) {
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                currentWeaponId,
                materials,
                Map.of(),
                inventory,
                lockedWeaponIds,
                List.copyOf(inventory.keySet()),
                List.copyOf(inventory.keySet()),
                List.copyOf(inventory.keySet()),
                currentWeaponId,
                Map.of(),
                Instant.now()
        ));
    }
}
