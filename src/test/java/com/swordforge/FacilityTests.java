package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.forge.FacilityService;
import com.swordforge.application.option.OptionService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.raid.RaidRecordEntity;
import com.swordforge.domain.raid.RaidRecordRepository;
import com.swordforge.domain.save.PlayerSaveData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/05 대장간 시설: unlocks, upgrade costs, effects (2026-12-11). */
@SpringBootTest
@AutoConfigureMockMvc
class FacilityTests {

    @Autowired private FacilityService facilityService;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private RaidRecordRepository raidRecordRepository;
    @Autowired private EnhanceService enhanceService;
    @Autowired private OptionService optionService;
    @Autowired private MockMvc mockMvc;

    @Test
    void furnaceStartsAtOneOthersOpenWithTheirRegion() {
        String u = "forge-unlock";
        playerSaveService.getOrCreate(u);
        Assertions.assertEquals(1, facilityService.level(u, "furnace"));
        Assertions.assertEquals(0, facilityService.level(u, "quench_tank"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> facilityService.upgrade(u, "quench_tank"));
        clear(u, "stonehead");
        Assertions.assertEquals(1, facilityService.level(u, "quench_tank"));
        Assertions.assertEquals(0, facilityService.level(u, "anvil"));
        Assertions.assertEquals(2.0, facilityService.idlePercent(u));
    }

    @Test
    void upgradeSpendsGoldAndTheBandMaterial() {
        String u = "forge-upgrade";
        rich(u);
        FacilityService.Cost first = facilityService.costFor(1);
        Assertions.assertEquals(2000, first.gold());
        Assertions.assertEquals("cracked_iron_piece", first.materialId());
        Assertions.assertEquals(6, first.materialAmount());
        Assertions.assertEquals("cold_ember_powder", facilityService.costFor(4).materialId());

        FacilityService.FacilityStatus after = facilityService.upgrade(u, "furnace");
        Assertions.assertEquals(2, after.level());
        Assertions.assertEquals(0.4, after.value(), 1e-9);
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        Assertions.assertEquals(1_000_000_000L - 2000, save.materials().get("gold"));
        Assertions.assertEquals(1000 - 6, save.materials().get("cracked_iron_piece"));
    }

    @Test
    void furnaceAndAnvilRaiseChances() {
        String u = "forge-effects";
        rich(u);
        var before = enhanceService.preview(u, playerSaveService.getOrCreate(u).currentWeaponId(), false);
        facilityService.upgrade(u, "furnace");     // Lv 2: +0.4%p
        var after = enhanceService.preview(u, playerSaveService.getOrCreate(u).currentWeaponId(), false);
        double forge = after.rateBreakdown().stream().filter(c -> c.key().equals("forge")).findFirst().orElseThrow().value();
        Assertions.assertEquals(0.004, forge, 1e-9);
        Assertions.assertEquals(Math.min(1.0, before.adjustedSuccessRate() + 0.002), after.adjustedSuccessRate(), 1e-9);

        clear(u, "stonehead");
        clear(u, "hwamuk");
        var plain = optionService.quote("jade_normal_01", 3);
        var withAnvil = optionService.quote(u, "jade_normal_01", 3);
        Assertions.assertEquals(plain.successRate() + 0.006, withAnvil.successRate(), 1e-9);
    }

    @Test
    void forgeApi() throws Exception {
        String u = "forge-api";
        rich(u);
        mockMvc.perform(get("/api/v1/forge").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].level").value(1))
                .andExpect(jsonPath("$.data[0].nextCost.gold").value(2000))
                .andExpect(jsonPath("$.data[1].unlocked").value(false));
        mockMvc.perform(post("/api/v1/forge/upgrade").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"facilityId\":\"furnace\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value(2));
        mockMvc.perform(post("/api/v1/forge/upgrade").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"facilityId\":\"soul_altar\"}"))
                .andExpect(status().isBadRequest());
    }

    private void rich(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Map<String, Long> materials = new HashMap<>(save.materials());
        materials.put("gold", 1_000_000_000L);
        materials.put("cracked_iron_piece", 1000L);
        playerSaveService.upsert(save.withMaterials(materials));
    }

    private void clear(String userId, String bossId) {
        RaidRecordEntity record = new RaidRecordEntity(userId, bossId);
        record.setHighestCleared(1);
        raidRecordRepository.save(record);
    }
}
