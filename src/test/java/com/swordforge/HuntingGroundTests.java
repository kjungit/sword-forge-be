package com.swordforge;

import com.swordforge.application.idle.HuntingGroundService;
import com.swordforge.application.idle.IdleIncomeService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.idle.IdleIncomeStateEntity;
import com.swordforge.domain.idle.IdleIncomeStateRepository;
import com.swordforge.domain.raid.RaidRecordEntity;
import com.swordforge.domain.raid.RaidRecordRepository;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponInstance;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/04 사냥터: unlocks from raids, region choice, material speed, 8 h offline (2026-12-10). */
@SpringBootTest
@AutoConfigureMockMvc
class HuntingGroundTests {

    @Autowired private HuntingGroundService huntingGroundService;
    @Autowired private IdleIncomeService idleIncomeService;
    @Autowired private IdleIncomeStateRepository stateRepository;
    @Autowired private RaidRecordRepository raidRecordRepository;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private WeaponStorageService weaponStorageService;
    @Autowired private MockMvc mockMvc;

    @Test
    void regionsOpenOnThePreviousRaidBoss() {
        String u = "hunt-unlock";
        playerSaveService.getOrCreate(u);
        Assertions.assertTrue(huntingGroundService.unlocked(u, 1));
        Assertions.assertFalse(huntingGroundService.unlocked(u, 2));
        Assertions.assertThrows(IllegalArgumentException.class, () -> idleIncomeService.selectRegion(u, 2));

        RaidRecordEntity record = new RaidRecordEntity(u, "stonehead");
        record.setHighestCleared(1);
        raidRecordRepository.save(record);
        Assertions.assertTrue(huntingGroundService.unlocked(u, 2));
        Assertions.assertFalse(huntingGroundService.unlocked(u, 3));

        idleIncomeService.selectRegion(u, 2);
        Assertions.assertEquals(2, huntingGroundService.regionOf(u));
        stateRepository.save(withLastClaim(u, 60));
        IdleIncomeService.IdleClaimResult claim = idleIncomeService.claim(u);
        Assertions.assertEquals(2, claim.region());
        Assertions.assertEquals("cold_ember_powder", claim.materialId());
    }

    @Test
    void materialSpeedFollowsWeaknessAndPower() {
        long recommended = huntingGroundService.recommendedAttack(2);          // 일반 10
        // region 2 is weak to jade: ×1.3 at full power
        Assertions.assertEquals(1.3, huntingGroundService.materialRate(2, "jade_normal_10", recommended, 0), 1e-9);
        Assertions.assertEquals(1.0, huntingGroundService.materialRate(2, "ember_normal_10", recommended, 0), 1e-9);
        // half the recommended attack: half speed; never below 25%
        Assertions.assertEquals(0.5, huntingGroundService.materialRate(2, "ember_normal_10", recommended / 2.0, 0), 1e-9);
        Assertions.assertEquals(0.25, huntingGroundService.materialRate(2, "ember_normal_10", 1, 0), 1e-9);
        // 수확 +10%
        Assertions.assertEquals(1.1, huntingGroundService.materialRate(2, "ember_normal_10", recommended, 10), 1e-9);
    }

    @Test
    void offlineTimeCountsUpToEightHours() {
        String u = "hunt-offline";
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        WeaponStorageService.Added added = weaponStorageService.add(save, "jade_normal_05", "test");
        WeaponInstance plain = added.instance().withOptions(new ArrayList<>());
        playerSaveService.upsert(weaponStorageService.replace(added.save(), plain).withEquipped(plain.instanceId()));
        stateRepository.save(withLastClaim(u, 12 * 3600));
        IdleIncomeService.IdleClaimResult claim = idleIncomeService.claim(u);
        Assertions.assertEquals(8 * 3600, claim.strikes());
        Assertions.assertEquals(8 * 3600L, claim.maxOfflineSeconds());
        // 봉인석: 일반 5 meets region 1's recommended attack, so one break per 10 minutes → 48 chests
        Assertions.assertEquals(48, claim.stoneBreaks());
        Assertions.assertEquals(240L, claim.chestMaterials().get("cracked_iron_piece"));     // 5 per chest
        int scrolls = claim.chestItems().getOrDefault("refine_scroll_normal", 0);
        Assertions.assertTrue(scrolls >= 5 && scrolls <= 43, "scrolls " + scrolls);         // 50% each, 48 rolls
        Assertions.assertEquals(scrolls, playerSaveService.getOrCreate(u).specialItems().getOrDefault("refine_scroll_normal", 0));
        Assertions.assertEquals(0.0, claim.crackPercent());
        Assertions.assertEquals(100.0 / 600, claim.crackPercentPerSecond(), 1e-9);
        // 침입자: 480 one-minute rolls at 20%, 2 materials each, an enemy of region 1 to show
        Assertions.assertTrue(claim.intruders() >= 50 && claim.intruders() <= 150, "intruders " + claim.intruders());
        Assertions.assertEquals(claim.intruders() * 2, claim.intruderMaterials());
        Assertions.assertTrue(java.util.List.of("dust_wraith", "pickaxe_skeleton", "boulder_toad").contains(claim.intruderEnemyId()));
        // the material total is idle drops plus the chests plus the intruders
        Assertions.assertEquals(claim.materialGained() + 240 + claim.intruderMaterials(), claim.totalMaterial());

        // 5 more minutes: half cracked, no break
        stateRepository.save(withLastClaim(u, 300));
        IdleIncomeService.IdleClaimResult half = idleIncomeService.claim(u);
        Assertions.assertEquals(0, half.stoneBreaks());
        Assertions.assertTrue(half.crackPercent() >= 50.0 && half.crackPercent() <= 50.4, "crack " + half.crackPercent());
    }

    @Test
    void groundsApi() throws Exception {
        String u = "hunt-api";
        playerSaveService.getOrCreate(u);
        mockMvc.perform(get("/api/v1/idle/grounds").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(8))
                .andExpect(jsonPath("$.data[0].selected").value(true))
                .andExpect(jsonPath("$.data[1].unlocked").value(false))
                .andExpect(jsonPath("$.data[1].goldBonusPercent").value(10))
                // the starter (attack 11) for an hour in region 1, before options
                .andExpect(jsonPath("$.data[0].goldPerHour").value(org.hamcrest.Matchers.greaterThanOrEqualTo(11 * 3600)));
        mockMvc.perform(post("/api/v1/idle/region").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"region\":3}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/idle/region").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"region\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.region").value(1));
    }

    private IdleIncomeStateEntity withLastClaim(String userId, long secondsAgo) {
        IdleIncomeStateEntity state = stateRepository.findById(userId).orElseGet(() -> new IdleIncomeStateEntity(userId, Instant.now()));
        state.setLastClaimedAt(Instant.now().minusSeconds(secondsAgo));
        return state;
    }
}
