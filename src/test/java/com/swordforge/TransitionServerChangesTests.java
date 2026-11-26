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
    void evolutionUsesLowestQualifyingStageFirst() {
        String userId = "transition-evo-lowest";
        saveWith(userId, "normal_10", evolutionMaterials(),
                Map.of("normal_01", 1, "normal_05", 1, "normal_06", 1, "normal_09", 1, "normal_10", 1), List.of());

        evolutionService.evolve(userId);

        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertFalse(inventory.containsKey("normal_05"));
        Assertions.assertFalse(inventory.containsKey("normal_06"));
        Assertions.assertEquals(1, inventory.get("normal_09"));
        Assertions.assertFalse(inventory.containsKey("normal_10"));
        Assertions.assertEquals(1, inventory.get("rare_01"));
    }

    @Test
    void evolutionNeverConsumesTheEvolvingWeaponAsMaterial() {
        String userId = "transition-evo-reserve";
        // Before the fix, normal_10 itself counted as "normal_05 or higher" and evolution passed with one sword short.
        saveWith(userId, "normal_10", evolutionMaterials(),
                Map.of("normal_01", 1, "normal_05", 1, "normal_10", 1), List.of());

        Assertions.assertThrows(IllegalArgumentException.class, () -> evolutionService.evolve(userId));
        Assertions.assertEquals("normal_10", playerSaveService.getOrCreate(userId).currentWeaponId());
    }

    @Test
    void evolutionSkipsLockedWeapons() {
        String userId = "transition-evo-locked";
        saveWith(userId, "normal_10", evolutionMaterials(),
                Map.of("normal_01", 1, "normal_05", 1, "normal_06", 1, "normal_08", 1, "normal_10", 1),
                List.of("normal_06"));

        evolutionService.evolve(userId);

        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertEquals(1, inventory.get("normal_06"));
        Assertions.assertFalse(inventory.containsKey("normal_05"));
        Assertions.assertFalse(inventory.containsKey("normal_08"));
    }

    @Test
    void rareToEpicEvolutionNeedsSpecificSwords() {
        String userId = "transition-evo-rare";
        Map<String, Integer> materials = Map.of("evolution_fixed_stone", 2, "grudge_iron_dust", 10);
        saveWith(userId, "rare_08", materials, Map.of("normal_01", 1, "rare_07", 2, "rare_08", 1), List.of());
        Assertions.assertThrows(IllegalArgumentException.class, () -> evolutionService.evolve(userId));

        saveWith(userId, "rare_08", materials,
                Map.of("normal_01", 1, "rare_05", 1, "rare_06", 1, "rare_08", 1), List.of());
        evolutionService.evolve(userId);
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals("epic_01", updated.currentWeaponId());
        Assertions.assertFalse(updated.weaponInventory().containsKey("rare_05"));
        Assertions.assertFalse(updated.weaponInventory().containsKey("rare_06"));
    }

    @Test
    void dismantleGivesTheMaximumFailureReward() {
        String userId = "transition-dismantle";
        saveWith(userId, "normal_01", Map.of("gold", 100), Map.of("normal_01", 1, "normal_03", 2), List.of());

        WeaponDismantleService.DismantleResult result =
                weaponDismantleService.dismantle(userId, Map.of("normal_03", 2));

        // normal_03 uses group normal_mid: cracked_iron_piece 3..6, cold_ember_powder 0..1
        Assertions.assertEquals(12, result.gainedMaterials().get("cracked_iron_piece"));
        Assertions.assertEquals(2, result.gainedMaterials().get("cold_ember_powder"));
        Assertions.assertFalse(result.weaponInventory().containsKey("normal_03"));
        Assertions.assertEquals(12, result.remainingMaterials().get("cracked_iron_piece"));
    }

    @Test
    void dismantleRejectsLockedStarterAndEquippedCopy() {
        String userId = "transition-dismantle-guard";
        saveWith(userId, "normal_04", Map.of("gold", 100),
                Map.of("normal_01", 1, "normal_03", 1, "normal_04", 1), List.of("normal_03"));

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("normal_03", 1)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("normal_01", 1)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponDismantleService.dismantle(userId, Map.of("normal_04", 1)));
    }

    @Test
    void supportSwordsRaiseTheThresholdAndAreConsumedOnFailure() {
        String userId = "transition-support";
        saveWith(userId, "rare_01", Map.of("gold", 1000),
                Map.of("normal_01", 1, "normal_10", 1, "rare_01", 1, "rare_06", 1), List.of());

        EnhanceService.EnhanceResult result = enhanceService.attempt(
                userId, "rare_01", false, null, Map.of("rare_06", 1, "normal_10", 1), 0.99);

        // base 0.82 + rare_06 (same grade, 6 x 0.5%p) + normal_10 (one grade lower, 10 x 0.2%p)
        Assertions.assertEquals(0.87, result.successThreshold(), 0.0001);
        Assertions.assertEquals(0.05, result.supportBonus(), 0.0001);
        Map<String, Integer> inventory = playerSaveService.getOrCreate(userId).weaponInventory();
        Assertions.assertFalse(inventory.containsKey("rare_06"));
        Assertions.assertFalse(inventory.containsKey("normal_10"));
    }

    @Test
    void supportBonusIsCappedAndValidated() {
        String userId = "transition-support-cap";
        saveWith(userId, "rare_01", Map.of("gold", 1000),
                Map.of("normal_01", 1, "rare_01", 1, "rare_08", 4), List.of());

        EnhanceService.EnhancePreview preview =
                enhanceService.preview(userId, "rare_01", false, null, Map.of("rare_08", 3));
        Assertions.assertEquals(0.10, preview.supportBonus(), 0.0001);
        Assertions.assertEquals(0.92, preview.adjustedSuccessRate(), 0.0001);

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.preview(userId, "rare_01", false, null, Map.of("rare_08", 4)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.preview(userId, "rare_01", false, null, Map.of("normal_01", 1)));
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
