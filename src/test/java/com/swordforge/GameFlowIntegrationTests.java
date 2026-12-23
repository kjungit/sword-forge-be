package com.swordforge;

import com.swordforge.application.evolution.EvolutionService;
import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.item.SpecialItemService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.shop.WeaponPurchaseService;
import com.swordforge.domain.save.PlayerSaveData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.closeTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GameFlowIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private WeaponPurchaseService weaponPurchaseService;

    @Autowired
    private EnhanceService enhanceService;

    @Autowired
    private EvolutionService evolutionService;

    @Autowired
    private SpecialItemService specialItemService;

    @Test
    void healthEndpointWorks() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("up"));
    }

    @Test
    void weaponCatalogReturnsAllWeapons() throws Exception {
        mockMvc.perform(get("/api/v1/weapons"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(81));
    }

    @Test
    void specialItemCatalogReturnsAllItems() throws Exception {
        mockMvc.perform(get("/api/v1/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(19));   // 6 tickets and boosts + 13 new items (plan/03)
    }

    @Test
    void saveEndpointCreatesDefaultSave() throws Exception {
        mockMvc.perform(get("/api/v1/saves/test-user-default"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWeaponId").value("jade_normal_01"))
                .andExpect(jsonPath("$.data.weaponInventory.jade_normal_01").value(1))
                .andExpect(jsonPath("$.data.materials.gold").value(100000));
    }

    @Test
    void saveUpsertPersistsInventory() throws Exception {
        String body = """
                {
                  "currentWeaponId": "jade_normal_01",
                  "materials": {"cracked_iron_piece": 12},
                  "specialItems": {},
                  "weaponInventory": {"jade_normal_01": 1},
                  "ownedWeaponIds": ["jade_normal_01"],
                  "unlockedWeaponShop": ["jade_normal_01"],
                  "discoveredWeaponIds": ["jade_normal_01"],
                  "highestReachedWeaponId": "jade_normal_01"
                }
                """;

        mockMvc.perform(
                        put("/api/v1/saves/test-user-upsert")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.materials.cracked_iron_piece").value(12));
    }

    @Test
    void weaponEquipEndpointChangesCurrentWeaponFromStorage() throws Exception {
        playerSaveService.upsert(new PlayerSaveData(
                "equip-user",
                "jade_normal_03",
                Map.of("gold", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_normal_02", 1, "jade_normal_03", 1),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                "jade_normal_03",
                Map.of(),
                java.time.Instant.now()
        ));
        String body = """
                {
                  "userId": "equip-user",
                  "weaponId": "jade_normal_02"
                }
                """;

        mockMvc.perform(
                        post("/api/v1/weapons/equip")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWeaponId").value("jade_normal_02"))
                .andExpect(jsonPath("$.data.weaponInventory.jade_normal_03").value(1));
    }

    @Test
    void weaponEquipEndpointRejectsUnownedWeapon() throws Exception {
        String body = """
                {
                  "userId": "equip-unowned-user",
                  "weaponId": "jade_normal_02"
                }
                """;

        mockMvc.perform(
                        post("/api/v1/weapons/equip")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void weaponLockEndpointPreventsSaleUntilUnlocked() throws Exception {
        String userId = "lock-sale-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("gold", 10),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_normal_02", 1),
                List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01", "jade_normal_02"),
                "jade_normal_02",
                Map.of(),
                java.time.Instant.now()
        ));
        String body = """
                {
                  "userId": "lock-sale-user",
                  "weaponId": "jade_normal_02"
                }
                """;

        mockMvc.perform(
                        post("/api/v1/weapons/lock")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weapons[?(@.weaponId == 'jade_normal_02')].locked").value(true));

        IllegalArgumentException locked = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> weaponPurchaseService.sell(userId, "jade_normal_02", 1)
        );
        Assertions.assertTrue(locked.getMessage().contains("locked"));

        mockMvc.perform(
                        post("/api/v1/weapons/unlock")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weapons[?(@.weaponId == 'jade_normal_02')].locked").value(false));

        WeaponPurchaseService.SaleResult result = weaponPurchaseService.sell(userId, "jade_normal_02", 1);
        Assertions.assertEquals(210, result.remainingGold());
    }

    @Test
    void weaponLockEndpointRejectsUnownedWeapon() throws Exception {
        String body = """
                {
                  "userId": "lock-unowned-user",
                  "weaponId": "jade_normal_02"
                }
                """;

        mockMvc.perform(
                        post("/api/v1/weapons/lock")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void specialItemGrantEndpointUpdatesSave() throws Exception {
        String body = """
                {
                  "userId": "grant-item-user",
                  "itemId": "enhance_rate_boost_5",
                  "amount": 2
                }
                """;

        mockMvc.perform(
                        post("/api/v1/items/grant")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.specialItems.enhance_rate_boost_5").value(2));
    }

    @Test
    void specialItemConsumeEndpointUpdatesSave() throws Exception {
        playerSaveService.upsert(new PlayerSaveData(
                "consume-item-user",
                "jade_normal_01",
                Map.of(),
                Map.of("enhance_rate_boost_5", 2),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        String body = """
                {
                  "userId": "consume-item-user",
                  "itemId": "enhance_rate_boost_5",
                  "amount": 1
                }
                """;

        mockMvc.perform(
                        post("/api/v1/items/consume")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.specialItems.enhance_rate_boost_5").value(1));
    }

    @Test
    void shopPurchaseConsumesMaterialsAndEquipsWeapon() {
        String userId = "purchase-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("cracked_iron_piece", 50),
                Map.of(),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        WeaponPurchaseService.PurchaseResult result = weaponPurchaseService.purchase(userId, "jade_normal_02");

        Assertions.assertEquals("jade_normal_02", result.equippedWeaponId());
        Assertions.assertEquals(48, result.remainingMaterials().get("cracked_iron_piece"));
    }

    @Test
    void shopSellWeaponAddsGoldAndPreservesStorage() {
        String userId = "sell-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_03",
                Map.of("gold", 10),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_normal_02", 1, "jade_normal_03", 1),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                List.of("jade_normal_01", "jade_normal_02", "jade_normal_03"),
                "jade_normal_03",
                Map.of(),
                java.time.Instant.now()
        ));

        WeaponPurchaseService.SaleResult result = weaponPurchaseService.sell(userId, "jade_normal_02", 1);

        // normal_02 sells for twice the gold invested to reach it (normal_01 enhance: 100)
        Assertions.assertEquals(200, result.totalGold());
        Assertions.assertEquals(210, result.remainingGold());
        Assertions.assertEquals("jade_normal_03", result.equippedWeaponId());
        Assertions.assertFalse(result.weaponInventory().containsKey("jade_normal_02"));
        Assertions.assertTrue(result.weaponInventory().containsKey("jade_normal_01"));
    }

    @Test
    void salePreviewUsesInvestedGoldFloor() {
        WeaponPurchaseService.SalePreview preview = weaponPurchaseService.salePreview("jade_normal_10");

        Assertions.assertEquals("jade_normal_10", preview.weaponId());
        // normal_01..09 enhance gold (plan/08 table): 100 + 200 + ... + 25,000
        Assertions.assertEquals(50_590, preview.investedGold());
        Assertions.assertEquals(101_180, preview.sellGold());
        Assertions.assertEquals(2.0, preview.profitMultiplier(), 0.0001);
    }

    @Test
    void sellingTheEquippedWeaponIsRejected() {
        // Instances: the equipped sword can no longer be sold (equip another sword first).
        String userId = "fallback-sale-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of(),
                Map.of(),
                Map.of("jade_rare_01", 1),
                List.of("jade_rare_01"),
                List.of("jade_rare_01"),
                List.of("jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> weaponPurchaseService.sell(userId, "jade_rare_01", 1)
        );
        Assertions.assertEquals("jade_rare_01", playerSaveService.getOrCreate(userId).currentWeaponId());
    }

    @Test
    void sellingOnlyStarterWeaponIsRejected() {
        String userId = "only-starter-sale-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of(),
                Map.of(),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        IllegalArgumentException ex = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> weaponPurchaseService.sell(userId, "jade_normal_01", 1)
        );
        Assertions.assertTrue(ex.getMessage().contains("starter"));
    }

    @Test
    void itemPurchaseConsumesGoldAndAddsItem() throws Exception {
        String userId = "item-purchase-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("gold", 100),
                Map.of(),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        String body = """
                {
                  "userId": "item-purchase-user",
                  "itemId": "enhance_rate_boost_5",
                  "amount": 2
                }
                """;

        mockMvc.perform(
                        post("/api/v1/items/purchase")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                // +5% boost = equipped sword's enhance cost (normal_01: 100) x 0.5, two of them
                .andExpect(jsonPath("$.data.totalGoldCost").value(100))
                .andExpect(jsonPath("$.data.remainingGold").value(0))
                .andExpect(jsonPath("$.data.specialItems.enhance_rate_boost_5").value(2));
    }

    @Test
    void idleClaimGrantsGoldFromCurrentWeaponDamage() throws Exception {
        String userId = "idle-claim-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_02",
                Map.of("gold", 0),
                Map.of(),
                Map.of("jade_normal_02", 1),
                List.of("jade_normal_02"),
                List.of("jade_normal_02"),
                List.of("jade_normal_02"),
                "jade_normal_02",
                Map.of(),
                java.time.Instant.now()
        ));
        String body = """
                {
                  "userId": "idle-claim-user"
                }
                """;

        mockMvc.perform(
                        post("/api/v1/idle/claim")
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weaponId").value("jade_normal_02"))
                .andExpect(jsonPath("$.data.damage").isNumber())
                .andExpect(jsonPath("$.data.goldGained").isNumber())
                .andExpect(jsonPath("$.data.totalGold").isNumber())
                .andExpect(jsonPath("$.data.lastClaimedAt").exists());
    }

    @Test
    void enhancePreviewReturnsRates() {
        EnhanceService.EnhancePreview preview = enhanceService.preview("jade_normal_01", false);
        Assertions.assertEquals("jade_normal_02", preview.nextWeaponId());
        Assertions.assertEquals(0.97, preview.baseSuccessRate(), 0.0001);
        Assertions.assertEquals(0.97, preview.successRate(), 0.0001);
        Assertions.assertEquals(100, preview.goldCost());
        Assertions.assertTrue(preview.requiredItems().isEmpty());
        Assertions.assertTrue(preview.canBreak());
        Assertions.assertTrue(preview.canAfford());
        Assertions.assertEquals("fail_destroyed", preview.failureResult());
    }

    @Test
    void normalEnhanceUsesBasicProtectionAndBoostItems() {
        String userId = "normal-gold-only-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("gold", 1_000),
                Map.of("basic_protection_ticket", 1, "enhance_rate_boost_10", 1),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult result = enhanceService.attempt(
                userId,
                "jade_normal_01",
                true,
                null,
                0.99
        );

        // Items apply to every grade: normal swords use the basic protection ticket.
        Assertions.assertEquals("protected_fail", result.outcome().name().toLowerCase());
        Assertions.assertTrue(result.protectionUsed());
        Assertions.assertNull(result.rateBoostItemId());
        Assertions.assertEquals(Map.of("enhance_rate_boost_10", 1), playerSaveService.getOrCreate(userId).specialItems());
        // The boost also applies to normal swords (97% + 10% capped at 100%).
        EnhanceService.EnhancePreview boosted = enhanceService.preview(userId, "jade_normal_01", false, "enhance_rate_boost_10");
        Assertions.assertEquals(1.0, boosted.adjustedSuccessRate(), 0.0001);
        Assertions.assertEquals(0.0, boosted.destroyChance(), 0.0001);
        Assertions.assertEquals(900, result.remainingGold());
        Assertions.assertTrue(result.remainingMaterials().containsKey("gold"));
    }

    @Test
    void rarePreviewReportsMissingProtectionItem() {
        String userId = "rare-missing-protection-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhancePreview preview = enhanceService.preview(userId, "jade_rare_01", true);

        Assertions.assertFalse(preview.useProtectionAvailable());
        Assertions.assertFalse(preview.canAfford());
        Assertions.assertTrue(preview.requiredItems().stream().anyMatch(item -> item.resourceId().equals("middle_protection_ticket")));
        // Rare+ enhancement is gold-only until hunting supplies grade materials (only normal swords cost materials).
        Assertions.assertTrue(preview.materialCost().isEmpty());
        Assertions.assertEquals(1, preview.missingResources().size());
        Assertions.assertEquals("middle_protection_ticket", preview.missingResources().get(0).resourceId());
        Assertions.assertEquals(0.0, preview.destroyChance(), 0.0001);
    }

    @Test
    void enhanceAttemptReturnsRetryContext() {
        String userId = "retry-context-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("gold", 1_000),
                Map.of(),
                Map.of("jade_normal_01", 1),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                List.of("jade_normal_01"),
                "jade_normal_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_normal_01", false, 0.0);

        Assertions.assertEquals("jade_normal_02", result.currentWeaponId());
        Assertions.assertEquals("jade_normal_02", result.equippedWeaponId());
        Assertions.assertEquals(900L, result.remainingMaterials().get("gold"));
        Assertions.assertTrue(result.canRetry());
        Assertions.assertNotNull(result.nextPreview());
        Assertions.assertEquals("jade_normal_03", result.nextPreview().nextWeaponId());
        Assertions.assertTrue(result.missingResources().isEmpty());
    }

    @Test
    void probabilityEndpointReturnsAdjustedEnhanceRates() throws Exception {
        String userId = "probability-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_07",
                Map.of("gold", 100),
                Map.of("enhance_rate_boost_10", 1),
                Map.of("jade_normal_01", 1, "jade_rare_07", 1),
                List.of("jade_normal_01", "jade_rare_07"),
                List.of("jade_normal_01", "jade_rare_07"),
                List.of("jade_normal_01", "jade_rare_07"),
                "jade_rare_07",
                Map.of("rare", 3),
                java.time.Instant.now()
        ));

        mockMvc.perform(get("/api/v1/probabilities/enhance/{weaponId}", "jade_rare_07")
                        .param("userId", userId)
                        .param("useProtection", "true")
                        .param("rateBoostItemId", "enhance_rate_boost_10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseSuccessRate").value(0.58))
                .andExpect(jsonPath("$.data.pityStack").value(3))
                .andExpect(jsonPath("$.data.pityBonus").value(0.06))
                .andExpect(jsonPath("$.data.protectionBonus").value(0.0))
                .andExpect(jsonPath("$.data.rateBoostBonus").value(0.1))
                .andExpect(jsonPath("$.data.adjustedSuccessRate").value(closeTo(0.74, 0.0001)));
    }

    @Test
    void probabilityEndpointMarksEvolutionBoundaries() throws Exception {
        mockMvc.perform(get("/api/v1/probabilities/enhance/{weaponId}", "jade_normal_10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enhancementAvailable").value(false))
                .andExpect(jsonPath("$.data.requiresEvolution").value(true))
                .andExpect(jsonPath("$.data.goldCost").value(0));
    }

    @Test
    void probabilityEndpointAppliesItemsToNormalGrade() throws Exception {
        mockMvc.perform(get("/api/v1/probabilities/enhance/{weaponId}", "jade_normal_01")
                        .param("useProtection", "true")
                        .param("rateBoostItemId", "enhance_rate_boost_10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.protectionSelected").value(true))
                .andExpect(jsonPath("$.data.protectionBonus").value(0.0))
                .andExpect(jsonPath("$.data.rateBoostBonus").value(0.1))
                .andExpect(jsonPath("$.data.adjustedSuccessRate").value(1.0));
    }

    @Test
    void enhanceFailureDestroysWeaponAndRewardsMaterials() {
        String userId = "enhance-fail-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_rare_01", false, 0.99);

        Assertions.assertEquals("fail_destroyed", result.outcome().name().toLowerCase());
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals("jade_rare_01", updated.currentWeaponId());
        Assertions.assertTrue(updated.weaponInventory().containsKey("jade_rare_01"));
        Assertions.assertTrue(updated.materials().containsKey("blue_black_jade_fragment"));
        Assertions.assertEquals(10_000_000L - 100_000L, updated.materials().get("gold"));
    }

    @Test
    void enhanceLogEndpointReturnsRecentLogs() throws Exception {
        String userId = "enhance-log-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        enhanceService.attempt(userId, "jade_rare_01", false, 0.99);

        mockMvc.perform(get("/api/v1/logs/enhance/{userId}", userId)
                        .param("outcome", "fail_destroyed")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].weaponId").value("jade_rare_01"))
                .andExpect(jsonPath("$.data.content[0].outcome").value("fail_destroyed"));
    }

    @Test
    void enhanceProtectedFailKeepsWeaponAndConsumesTicket() {
        String userId = "enhance-protected-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of("middle_protection_ticket", 1),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_rare_01", true, 0.99);

        Assertions.assertEquals("protected_fail", result.outcome().name().toLowerCase());
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals("jade_rare_01", updated.currentWeaponId());
        Assertions.assertEquals(0, updated.specialItems().getOrDefault("middle_protection_ticket", 0));
        Assertions.assertTrue(updated.weaponInventory().containsKey("jade_rare_01"));
    }

    @Test
    void specialItemGrantAndConsumeWorks() {
        String userId = "item-user";
        specialItemService.grant(userId, "enhance_rate_boost_5", 2);
        PlayerSaveData granted = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(2, granted.specialItems().get("enhance_rate_boost_5"));

        specialItemService.consume(userId, "enhance_rate_boost_5", 1);
        PlayerSaveData consumed = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(1, consumed.specialItems().get("enhance_rate_boost_5"));
    }

    @Test
    void rewardLogEndpointReturnsRecentLogs() throws Exception {
        String userId = "reward-log-user";
        specialItemService.grant(userId, "enhance_rate_boost_5", 2);

        mockMvc.perform(get("/api/v1/logs/rewards/{userId}", userId)
                        .param("rewardKind", "special_item")
                        .param("sourceType", "item_grant"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].rewardKind").value("special_item"))
                .andExpect(jsonPath("$.data.content[0].rewardId").value("enhance_rate_boost_5"))
                .andExpect(jsonPath("$.data.content[0].amount").value(2));
    }

    @Test
    void economyLogEndpointTracksGoldSourcesAndSinks() throws Exception {
        String userId = "economy-log-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_01",
                Map.of("gold", 100),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_normal_02", 1),
                List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01", "jade_normal_02"),
                "jade_normal_02",
                Map.of(),
                java.time.Instant.now()
        ));

        weaponPurchaseService.sell(userId, "jade_normal_02", 1);
        specialItemService.purchase(userId, "enhance_rate_boost_5", 1);

        mockMvc.perform(get("/api/v1/logs/economy/{userId}", userId)
                        .param("transactionType", "weapon_sale")
                        .param("resourceId", "gold"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].amount").value(200))
                .andExpect(jsonPath("$.data.content[0].balanceAfter").value(300));

        mockMvc.perform(get("/api/v1/logs/economy/{userId}", userId)
                        .param("transactionType", "item_purchase_gold_cost")
                        .param("resourceId", "gold"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].amount").value(-50))
                .andExpect(jsonPath("$.data.content[0].balanceAfter").value(250));
    }

    @Test
    void enhanceConsumesBoostItemAndUsesItsBonus() {
        String userId = "enhance-boost-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_07",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of("enhance_rate_boost_10", 1),
                Map.of("jade_normal_01", 1, "jade_rare_07", 1),
                List.of("jade_normal_01", "jade_rare_07"),
                List.of("jade_normal_01", "jade_rare_07"),
                List.of("jade_normal_01", "jade_rare_07"),
                "jade_rare_07",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_rare_07", false, "enhance_rate_boost_10", 0.18);

        Assertions.assertEquals("success", result.outcome().name().toLowerCase());
        Assertions.assertEquals("enhance_rate_boost_10", result.rateBoostItemId());
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(0, updated.specialItems().getOrDefault("enhance_rate_boost_10", 0));
        Assertions.assertEquals("jade_rare_08", updated.currentWeaponId());
    }

    @Test
    void gradeCapEnhancementRequiresEvolution() {
        String userId = "grade-cap-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_08",
                Map.of(),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_08", 1),
                List.of("jade_normal_01", "jade_rare_08"),
                List.of("jade_normal_01", "jade_rare_08"),
                List.of("jade_normal_01", "jade_rare_08"),
                "jade_rare_08",
                Map.of(),
                java.time.Instant.now()
        ));

        IllegalArgumentException ex = Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> enhanceService.attempt(userId, "jade_rare_08", false, 0.0)
        );
        Assertions.assertTrue(ex.getMessage().contains("requires evolution"));
    }

    @Test
    void pityStackIncreasesAfterFailureAndAddsSuccessBonus() {
        String userId = "pity-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of(),
                java.time.Instant.now()
        ));

        EnhanceService.EnhanceResult failed = enhanceService.attempt(userId, "jade_rare_01", false, 0.99);
        Assertions.assertEquals(1, failed.pityStackAfter());
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).pityStacks().get("rare"));

        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_rare_01",
                Map.of("gold", 10_000_000, "blue_black_jade_fragment", 20),
                Map.of(),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                List.of("jade_normal_01", "jade_rare_01"),
                "jade_rare_01",
                Map.of("rare", 1),
                java.time.Instant.now()
        ));
        EnhanceService.EnhanceResult succeeded = enhanceService.attempt(userId, "jade_rare_01", false, 0.83);
        Assertions.assertEquals("success", succeeded.outcome().name().toLowerCase());
        Assertions.assertEquals(0.02, succeeded.pityBonus(), 0.0001);
        Assertions.assertEquals(1, succeeded.pityStackAfter());
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).pityStacks().get("rare"));
    }

    @Test
    void evolutionPreviewReturnsTargetWeapon() {
        EvolutionService.EvolutionPreview preview = evolutionService.preview("jade_normal_10");
        Assertions.assertEquals("jade_rare_01", preview.toWeaponId());
        Assertions.assertEquals(1, preview.requiredMaterials().get("evolution_fixed_stone"));
        Assertions.assertEquals(6, preview.requiredMaterials().get("cold_ember_powder"));
    }

    @Test
    void evolutionConsumesResourcesAndUpgradesWeapon() {
        String userId = "evolution-user";
        playerSaveService.upsert(new PlayerSaveData(
                userId,
                "jade_normal_10",
                Map.of(
                        "cracked_iron_piece", 150,
                        "cold_ember_powder", 40,
                        "evolution_fixed_stone", 2
                ),
                Map.of(),
                // normal -> rare now also needs two "normal stage 5 or higher" swords.
                Map.of("jade_normal_01", 1, "jade_normal_05", 1, "jade_normal_07", 1, "jade_normal_10", 1),
                List.of(),
                List.of("jade_normal_01", "jade_normal_05", "jade_normal_07", "jade_normal_10"),
                List.of("jade_normal_01", "jade_normal_10"),
                List.of("jade_normal_01", "jade_normal_10"),
                "jade_normal_10",
                Map.of(),
                java.time.Instant.now()
        ));

        EvolutionService.EvolutionResult result = evolutionService.evolve(userId);

        Assertions.assertEquals("jade_rare_01", result.toWeaponId());
        PlayerSaveData updated = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals("jade_rare_01", updated.currentWeaponId());
        Assertions.assertTrue(updated.weaponInventory().containsKey("jade_rare_01"));
        Assertions.assertFalse(updated.weaponInventory().containsKey("jade_normal_05"));
        Assertions.assertFalse(updated.weaponInventory().containsKey("jade_normal_07"));
    }
}
