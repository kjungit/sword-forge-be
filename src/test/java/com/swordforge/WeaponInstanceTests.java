package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.shop.WeaponPurchaseService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponInventoryService;
import com.swordforge.application.weapon.StorageCapacityService;
import com.swordforge.domain.enhance.EnhanceOutcome;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.save.PlayerSaveEntity;
import com.swordforge.domain.save.PlayerSaveRepository;
import com.swordforge.domain.weapon.WeaponInstance;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Per-sword instances and lineage ids (.docs/unity-transition/plan/07_검_인스턴스_API.md). */
@SpringBootTest
@AutoConfigureMockMvc
class WeaponInstanceTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private PlayerSaveRepository playerSaveRepository;

    @Autowired
    private EnhanceService enhanceService;

    @Autowired
    private WeaponInventoryService weaponInventoryService;

    @Autowired
    private WeaponPurchaseService weaponPurchaseService;

    @Autowired
    private WeaponCatalogService weaponCatalogService;

    @Test
    void catalogHasThreeLineagesWithSameSlotNumbers() {
        Assertions.assertEquals(81, weaponCatalogService.findAll().size());
        var jade = weaponCatalogService.findById("jade_rare_06");
        var ember = weaponCatalogService.findById("ember_rare_06");
        Assertions.assertEquals("rare_06", ember.slotId());
        Assertions.assertEquals("ember", ember.lineage());
        Assertions.assertEquals(jade.attackPower(), ember.attackPower());
        Assertions.assertEquals(jade.successRate(), ember.successRate());
        Assertions.assertEquals("ember_rare_07", ember.nextWeaponId());
        Assertions.assertNotEquals(jade.nameKo(), ember.nameKo());
        // Legacy ids are read as jade.
        Assertions.assertEquals("jade_normal_03", weaponCatalogService.findById("normal_03").id());
    }

    @Test
    void newSaveHasOneEquippedJadeStarter() throws Exception {
        PlayerSaveData save = playerSaveService.getOrCreate("instance-new");
        Assertions.assertEquals(1, save.weapons().size());
        WeaponInstance starter = save.weapons().get(0);
        Assertions.assertEquals("jade_normal_01", starter.weaponId());
        Assertions.assertTrue(starter.starter());
        Assertions.assertEquals(starter.instanceId(), save.equippedInstanceId());
        Assertions.assertEquals(List.of("jade"), save.unlockedLineages());

        mockMvc.perform(get("/api/v1/saves/instance-new"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.equippedInstanceId").value(starter.instanceId()))
                .andExpect(jsonPath("$.data.weapons[0].weaponId").value("jade_normal_01"))
                .andExpect(jsonPath("$.data.weapons[0].form").value("base"))
                .andExpect(jsonPath("$.data.storageLimit").value(StorageCapacityService.BASE_CAPACITY))
                .andExpect(jsonPath("$.data.storage.adsToNextTier").value(10))
                .andExpect(jsonPath("$.data.currentWeaponId").value("jade_normal_01"));
    }

    @Test
    void enhancingTheStarterKeepsAFreshStarter() throws Exception {
        String userId = "instance-success";
        PlayerSaveData before = playerSaveService.getOrCreate(userId);
        long starterId = before.equippedInstanceId();

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_normal_01", false, 0.0);

        Assertions.assertEquals(EnhanceOutcome.SUCCESS, result.outcome());
        Assertions.assertEquals(starterId, result.weapon().instanceId());
        Assertions.assertEquals("jade_normal_02", result.weapon().weaponId());
        Assertions.assertFalse(result.weapon().starter());

        // the lineage keeps one protected starter: a fresh normal_01 appears in storage
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(2, after.weapons().size());
        Assertions.assertEquals(starterId, after.equippedInstanceId());
        WeaponInstance starter = after.weapons().stream().filter(WeaponInstance::starter).findFirst().orElseThrow();
        Assertions.assertEquals("jade_normal_01", starter.weaponId());
        Assertions.assertEquals(1, after.weapons().stream().filter(WeaponInstance::starter).count());

        // HTTP: enhance by instance id
        mockMvc.perform(post("/api/v1/enhance/attempt")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"instanceId\":" + (starterId + 1000) + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void enhanceSuccessLeavesNoPreviousStage() {
        String userId = "instance-no-remnant";
        playerSaveService.upsert(legacySave(userId, "jade_normal_04", Map.of("gold", 100_000, "cracked_iron_piece", 10),
                Map.of("jade_normal_01", 1, "jade_normal_04", 1), List.of()));
        long equippedId = playerSaveService.getOrCreate(userId).equippedInstanceId();

        EnhanceService.EnhanceResult first = enhanceService.attempt(userId, "jade_normal_04", false, 0.0);
        EnhanceService.EnhanceResult second = enhanceService.attempt(userId, "jade_normal_05", false, 0.0);

        Assertions.assertEquals(EnhanceOutcome.SUCCESS, first.outcome());
        Assertions.assertEquals(EnhanceOutcome.SUCCESS, second.outcome());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        // only the starter and the sword that was enhanced (same instance, now normal_06)
        Assertions.assertEquals(2, after.weapons().size());
        Assertions.assertEquals(equippedId, after.equippedInstanceId());
        Assertions.assertEquals("jade_normal_06", after.currentWeaponId());
        Assertions.assertFalse(after.weaponInventory().containsKey("jade_normal_04"));
        Assertions.assertFalse(after.weaponInventory().containsKey("jade_normal_05"));
    }

    @Test
    void enhancingWithAFullStorageAddsNothing() {
        String userId = "instance-full";
        playerSaveService.upsert(legacySave(userId, "jade_normal_02", Map.of("gold", 1000),
                Map.of("jade_normal_01", 1, "jade_normal_02", StorageCapacityService.BASE_CAPACITY - 1), List.of()));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_normal_02", false, 0.0);

        Assertions.assertEquals(EnhanceOutcome.SUCCESS, result.outcome());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(StorageCapacityService.BASE_CAPACITY, after.weapons().size());
        Assertions.assertEquals("jade_normal_03", after.currentWeaponId());
    }

    @Test
    void destroyedRareFallsBackToTheGradeFloor() {
        String userId = "instance-floor";
        PlayerSaveData seeded = playerSaveService.upsert(legacySave(userId, "jade_rare_03", Map.of("gold", 1_000_000, "blue_black_jade_fragment", 5),
                Map.of("jade_normal_01", 1, "jade_rare_03", 1), List.of()));
        long destroyedId = seeded.equippedInstanceId();
        Assertions.assertTrue(seeded.discoveredWeaponIds().contains("jade_rare_03"));
        playerSaveService.upsert(seeded.withProgress(
                seeded.unlockedWeaponShop(), List.of("jade_normal_01", "jade_rare_01", "jade_rare_03"), "jade_rare_03"));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_rare_03", false, 0.999);

        Assertions.assertEquals(EnhanceOutcome.FAIL_DESTROYED, result.outcome());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertTrue(after.find(destroyedId).isEmpty());
        Assertions.assertEquals("jade_rare_01", after.currentWeaponId());
        Assertions.assertEquals("floor", after.equipped().orElseThrow().source());
    }

    @Test
    void lockingOneCopyLeavesTheOtherSellable() {
        String userId = "instance-lock";
        playerSaveService.upsert(legacySave(userId, "jade_normal_01", Map.of("gold", 0),
                Map.of("jade_normal_01", 1, "jade_normal_04", 2), List.of()));
        List<Long> copies = idsOf(userId, "jade_normal_04");

        weaponInventoryService.lock(userId, copies.get(0));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponPurchaseService.sellInstances(userId, List.of(copies.get(0))));

        WeaponPurchaseService.SaleResult sale = weaponPurchaseService.sellInstances(userId, List.of(copies.get(1)));
        Assertions.assertEquals(List.of(copies.get(1)), sale.instanceIds());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertTrue(after.require(copies.get(0)).locked());
        Assertions.assertTrue(after.find(copies.get(1)).isEmpty());
    }

    @Test
    void starterAndEquippedCannotBeSold() {
        String userId = "instance-guard";
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        long starter = save.equippedInstanceId();
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponPurchaseService.sellInstances(userId, List.of(starter)));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponInventoryService.lock(userId, starter));
    }

    @Test
    void restartEquipsTheStarterAndKeepsTheSword() throws Exception {
        String userId = "instance-restart";
        playerSaveService.upsert(legacySave(userId, "jade_normal_07", Map.of("gold", 0),
                Map.of("jade_normal_01", 1, "jade_normal_07", 1), List.of()));
        long seventh = idsOf(userId, "jade_normal_07").get(0);

        mockMvc.perform(post("/api/v1/weapons/restart")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"lineage\":\"jade\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentWeaponId").value("jade_normal_01"));
        Assertions.assertTrue(playerSaveService.getOrCreate(userId).find(seventh).isPresent());

        mockMvc.perform(post("/api/v1/weapons/restart")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"lineage\":\"ember\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void supportSwordsAreSentAsInstanceIds() throws Exception {
        String userId = "instance-support";
        playerSaveService.upsert(legacySave(userId, "jade_rare_01", Map.of("gold", 1000),
                Map.of("jade_normal_01", 1, "jade_rare_01", 1, "ember_rare_06", 1), List.of()));
        long support = idsOf(userId, "ember_rare_06").get(0);
        long equipped = playerSaveService.getOrCreate(userId).equippedInstanceId();

        mockMvc.perform(post("/api/v1/enhance/preview")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"instanceId\":" + equipped
                                + ",\"supportInstanceIds\":[" + support + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weaponId").value("jade_rare_01"))
                .andExpect(jsonPath("$.data.supportBonus").value(0.02));
    }

    @Test
    void legacySaveRowIsExpandedIntoInstancesOnRead() {
        String userId = "instance-legacy-row";
        playerSaveRepository.save(new PlayerSaveEntity(
                userId,
                "normal_03",
                "{\"gold\":50}",
                "{}",
                "{\"normal_01\":1,\"normal_03\":2,\"rare_02\":1}",
                "[\"rare_02\"]",
                "[\"normal_01\",\"normal_03\",\"rare_02\"]",
                "[\"normal_01\",\"normal_03\",\"rare_02\"]",
                "[\"normal_01\",\"normal_03\",\"rare_02\"]",
                "rare_02",
                "{}",
                Instant.now()
        ));

        PlayerSaveData save = playerSaveService.getOrCreate(userId);

        Assertions.assertEquals(4, save.weapons().size());
        Assertions.assertEquals("jade_normal_03", save.currentWeaponId());
        Assertions.assertEquals(Map.of("jade_normal_01", 1, "jade_normal_03", 2, "jade_rare_02", 1), save.weaponInventory());
        Assertions.assertTrue(save.weapons().stream().filter(w -> w.weaponId().equals("jade_rare_02")).allMatch(WeaponInstance::locked));
        Assertions.assertEquals(1, save.weapons().stream().filter(WeaponInstance::starter).count());
        Assertions.assertTrue(save.discoveredWeaponIds().contains("jade_rare_02"));
        Assertions.assertEquals("jade_rare_02", save.highestReachedWeaponId());

        // Writing it back stores instances; reading again gives the same ids.
        PlayerSaveData written = playerSaveService.upsert(save);
        Assertions.assertEquals(
                written.weapons().stream().map(WeaponInstance::instanceId).toList(),
                playerSaveService.getOrCreate(userId).weapons().stream().map(WeaponInstance::instanceId).toList());
    }

    @Autowired
    private StorageCapacityService storageCapacityService;

    @Test
    void storageCapacityGrowsWithAdsRewardsAndPurchase() {
        String userId = "instance-storage";
        playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(30, capacity(userId));
        for (int i = 0; i < 9; i++) {
            storageCapacityService.recordAdWatched(userId);
        }
        Assertions.assertEquals(30, capacity(userId));
        storageCapacityService.recordAdWatched(userId);            // 10 ads
        Assertions.assertEquals(60, capacity(userId));
        for (int i = 0; i < 20; i++) {
            storageCapacityService.recordAdWatched(userId);        // 30 ads
        }
        Assertions.assertEquals(100, capacity(userId));
        storageCapacityService.grantBonusSlots(userId, 20);         // free path stops at 100
        Assertions.assertEquals(100, capacity(userId));
        storageCapacityService.applyPurchase(userId);
        Assertions.assertEquals(200, capacity(userId));

        String other = "instance-storage-bonus";
        playerSaveService.getOrCreate(other);
        storageCapacityService.grantBonusSlots(other, 10);
        Assertions.assertEquals(40, capacity(other));
    }

    @Test
    void exchangeIsRejectedWhenStorageIsFull() {
        String userId = "instance-storage-full";
        playerSaveService.upsert(legacySave(userId, "jade_normal_01", Map.of("gold", 1000, "cracked_iron_piece", 100),
                Map.of("jade_normal_01", 1, "jade_normal_02", StorageCapacityService.BASE_CAPACITY - 1), List.of()));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> weaponPurchaseService.purchase(userId, "jade_normal_02"));
    }

    private int capacity(String userId) {
        return StorageCapacityService.capacityOf(playerSaveService.getOrCreate(userId).storage());
    }

    private List<Long> idsOf(String userId, String weaponId) {
        return playerSaveService.getOrCreate(userId).weapons().stream()
                .filter(weapon -> weapon.weaponId().equals(weaponId))
                .map(WeaponInstance::instanceId)
                .toList();
    }

    private PlayerSaveData legacySave(
            String userId,
            String currentWeaponId,
            Map<String, Integer> materials,
            Map<String, Integer> inventory,
            List<String> locked
    ) {
        return new PlayerSaveData(
                userId,
                currentWeaponId,
                materials,
                Map.of(),
                inventory,
                locked,
                List.copyOf(inventory.keySet()),
                List.copyOf(inventory.keySet()),
                List.copyOf(inventory.keySet()),
                currentWeaponId,
                Map.of(),
                Instant.now()
        );
    }
}
