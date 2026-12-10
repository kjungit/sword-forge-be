package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.mission.MissionService;
import com.swordforge.application.save.PlayerSaveService;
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

/** 미션·출석 (2026-12-11): progress from existing records, one claim per period, attendance cycle. */
@SpringBootTest
@AutoConfigureMockMvc
class MissionTests {

    @Autowired private MissionService missionService;
    @Autowired private EnhanceService enhanceService;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private MockMvc mockMvc;

    @Test
    void enhanceAttemptsCompleteTheDailyMissionOnce() {
        String u = "mission-enhance";
        rich(u);
        for (int i = 0; i < 5; i++) {
            // enhance the starter, then equip the fresh starter again
            enhanceService.attempt(u, "jade_normal_01", false, 0.0);
            String current = playerSaveService.getOrCreate(u).currentWeaponId();
            if (!current.equals("jade_normal_01")) {
                playerSaveService.upsert(playerSaveService.getOrCreate(u).withEquipped(starterId(u)));
            }
        }
        MissionService.Status status = missionService.status(u);
        MissionService.MissionView enhance = status.daily().stream().filter(m -> m.id().equals("daily_enhance")).findFirst().orElseThrow();
        Assertions.assertEquals(5, enhance.progress());
        Assertions.assertTrue(enhance.done());
        Assertions.assertEquals(5, status.weekly().stream().filter(m -> m.id().equals("weekly_enhance")).findFirst().orElseThrow().progress());

        long goldBefore = playerSaveService.goldOf(playerSaveService.getOrCreate(u).materials());
        MissionService.Reward reward = missionService.claim(u, "daily_enhance");
        Assertions.assertEquals(200, reward.gold());                           // normal_01 cost 100 × 2
        Assertions.assertEquals(goldBefore + 200, playerSaveService.goldOf(playerSaveService.getOrCreate(u).materials()));
        Assertions.assertThrows(IllegalArgumentException.class, () -> missionService.claim(u, "daily_enhance"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> missionService.claim(u, "daily_raid"));      // 0/1
        Assertions.assertThrows(IllegalArgumentException.class, () -> missionService.claim(u, MissionService.DAILY_ALL));
        Assertions.assertThrows(IllegalArgumentException.class, () -> missionService.claim(u, "nothing"));
    }

    @Test
    void attendanceOncePerDayAlongTheCycle() {
        String u = "mission-attend";
        playerSaveService.getOrCreate(u);
        MissionService.Status before = missionService.status(u);
        Assertions.assertEquals(1, before.attendance().cycleDay());
        Assertions.assertFalse(before.attendance().claimedToday());
        MissionService.Reward day1 = missionService.attend(u);
        Assertions.assertEquals(200, day1.gold());
        Assertions.assertThrows(IllegalArgumentException.class, () -> missionService.attend(u));
        MissionService.Status after = missionService.status(u);
        Assertions.assertTrue(after.attendance().claimedToday());
        Assertions.assertEquals(1, after.attendance().days());
        Assertions.assertEquals(1, after.attendance().cycleDay());
        Assertions.assertEquals(7, after.attendance().rewards().size());
    }

    @Test
    void missionApi() throws Exception {
        String u = "mission-api";
        playerSaveService.getOrCreate(u);
        mockMvc.perform(get("/api/v1/missions").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.daily.length()").value(5))
                .andExpect(jsonPath("$.data.weekly.length()").value(4))
                .andExpect(jsonPath("$.data.attendance.cycleDay").value(1));
        mockMvc.perform(post("/api/v1/missions/attendance").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/missions/claim").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"missionId\":\"daily_raid\"}"))
                .andExpect(status().isBadRequest());
    }

    private void rich(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Map<String, Long> materials = new HashMap<>(save.materials());
        materials.put("gold", 1_000_000L);
        playerSaveService.upsert(save.withMaterials(materials));
    }

    private long starterId(String userId) {
        return playerSaveService.getOrCreate(userId).weapons().stream()
                .filter(w -> w.starter() && w.weaponId().equals("jade_normal_01")).findFirst().orElseThrow().instanceId();
    }
}
