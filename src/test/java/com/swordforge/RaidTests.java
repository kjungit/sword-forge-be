package com.swordforge;

import com.swordforge.application.minigame.MinigameService;
import com.swordforge.application.raid.RaidRules;
import com.swordforge.application.raid.RaidService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponInstance;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/04 레이드: server-computed battle, stages, entries, rewards, sweep (2026-12-10). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MinigameTests.Clocks.class)
class RaidTests {

    @Autowired private MinigameTests.MovableClock clock;
    @Autowired private RaidService raidService;
    @Autowired private MinigameService minigameService;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private WeaponStorageService weaponStorageService;
    @Autowired private MockMvc mockMvc;
    @Autowired private com.swordforge.domain.raid.RaidRecordRepository raidRecordRepository;
    @Autowired private com.swordforge.application.economy.EconomyScaleService economyScaleService;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.parse("2026-12-01T03:00:00Z"));
    }

    @Test
    void rulesRunStagesBackToBackAndTapsOnlyAddCrits() {
        RaidRules.Params p = new RaidRules.Params(1, 1000, 0.15, 30, 1, 5, 0.0, 1.5, new double[]{100});
        RaidRules.Outcome plain = RaidRules.run(p, 7, Set.of());
        // stage 1: 10 hits, stage 2 (1150): 12 hits, stage 3 (1322): 8 hits left
        Assertions.assertEquals(List.of(1, 2), plain.cleared());
        Assertions.assertEquals(3, plain.finalStage());
        Assertions.assertEquals(800, plain.finalDealt());
        Assertions.assertEquals(30, plain.hits().size());
        Assertions.assertEquals(5000, plain.hits().get(4).t());
        Assertions.assertTrue(plain.hits().get(4).weak());

        RaidRules.Outcome tapped = RaidRules.run(p, 7, Set.of(5, 10, 15, 20, 25, 30));
        Assertions.assertEquals(6, tapped.tappedWeakPoints());
        Assertions.assertEquals(3000 + 6 * 50, tapped.totalDamage());
        Assertions.assertTrue(tapped.hits().get(9).crit());
        // 무명: weakness by thirds of the stage HP
        RaidRules.Params phases = new RaidRules.Params(1, 900, 0.15, 30, 1, 5, 0.0, 1.5, new double[]{100, 10, 100});
        RaidRules.Outcome mumyeong = RaidRules.run(phases, 1, Set.of());
        Assertions.assertEquals(10, mumyeong.hits().get(3).damage());
    }

    @Test
    void aStrongSwordClearsStagesAndGetsFirstClearRewards() {
        String u = "raid-strong";
        equip(u, "jade_rare_06");
        RaidService.Start start = raidService.start(u, "stonehead");
        Assertions.assertEquals(1, start.startStage());
        Assertions.assertEquals(79L * 30, start.stageHp());                      // 일반 5 attack × 30
        Assertions.assertEquals(List.of(5000L, 10000L, 15000L, 20000L, 25000L, 30000L), start.weakPointTimes());
        Assertions.assertEquals(2, start.entriesLeft());

        clock.advance(Duration.ofSeconds(31));
        RaidService.Finish finish = raidService.finish(u, start.sessionId(), List.of(4500L, 9800L, 12000L));
        Assertions.assertTrue(finish.cleared().size() >= 5, "cleared " + finish.cleared());
        Assertions.assertEquals(2, finish.tappedWeakPoints());                   // 12000 is outside a window
        Assertions.assertEquals(15, finish.chests());
        // stage 1: 3 tickets; every 5th stage: 1 ticket, 혼돈 재련서 1, 혼백 보존부 1
        long fives = finish.cleared().stream().filter(s -> s % 5 == 0).count();
        Assertions.assertEquals(3 + fives, (long) finish.firstClearReward().items().get("basic_protection_ticket"));
        Assertions.assertEquals(fives, (long) finish.firstClearReward().items().get("soul_keeper_charm"));
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        Assertions.assertEquals(finish.firstClearReward().items().get("basic_protection_ticket"),
                save.specialItems().get("basic_protection_ticket"));
        // chest gold: the reference sword's cost × 0.1 × stage, at the player's sword's economy scale (economy.json)
        long perChest = economyScaleService.scaleGold((long) Math.floor(1600 * 0.1 * (1 + 0.1 * (finish.finalStage() - 1))), "jade_rare_06");
        long expected = perChest * 15 * (finish.weekly() ? 2 : 1);
        Assertions.assertEquals(expected, finish.chestReward().materials().get("gold"));

        // the next boss opened; the next battle starts past the cleared stages
        var status = raidService.status(u);
        Assertions.assertTrue(status.bosses().get(1).unlocked());
        Assertions.assertFalse(status.bosses().get(2).unlocked());
        Assertions.assertEquals(finish.highestCleared() + 1, status.bosses().get(0).nextStage());
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.finish(u, start.sessionId(), List.of()));

        // 화묵 stage 1 gives the ember seed
        RaidService.Start second = raidService.start(u, "hwamuk");
        clock.advance(Duration.ofSeconds(31));
        RaidService.Finish hwamuk = raidService.finish(u, second.sessionId(), List.of());
        Assertions.assertEquals(1, hwamuk.firstClearReward().items().get("ember_seed"));
    }

    @Test
    void threeEntriesADaySweepIncluded() {
        String u = "raid-entries";
        equip(u, "jade_normal_03");
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.sweep(u, "stonehead"));   // no record
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.start(u, "hwamuk"));     // locked
        RaidService.Start start = raidService.start(u, "stonehead");
        clock.advance(Duration.ofSeconds(31));
        RaidService.Finish weak = raidService.finish(u, start.sessionId(), List.of());
        Assertions.assertTrue(weak.cleared().isEmpty());                         // 일반 3 is below the reference sword
        Assertions.assertTrue(weak.chests() >= 1);

        RaidService.Sweep sweep = raidService.sweep(u, "stonehead");
        Assertions.assertEquals(weak.chests(), sweep.chests());
        Assertions.assertEquals(1, sweep.entriesLeft());
        raidService.start(u, "stonehead");
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.start(u, "stonehead"));
        // 03:00 UTC is 12:00 KST: the entries come back 17 hours later
        Assertions.assertEquals(17 * 3600L - 31, raidService.status(u).entriesResetInSeconds());
        // a new day at 05:00 KST
        clock.set(Instant.parse("2026-12-01T20:00:00Z"));
        Assertions.assertEquals(3, raidService.entriesLeft(u));
    }

    @Test
    void sessionsExpireAndBelongToTheirPlayer() {
        String u = "raid-session";
        equip(u, "jade_normal_05");
        RaidService.Start start = raidService.start(u, "stonehead");
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.finish("someone-else", start.sessionId(), List.of()));
        clock.advance(Duration.ofMinutes(11));
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.finish(u, start.sessionId(), List.of()));
    }

    @Test
    void raidApi() throws Exception {
        String u = "raid-api";
        equip(u, "jade_rare_01");
        mockMvc.perform(get("/api/v1/raids").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bosses.length()").value(8))
                .andExpect(jsonPath("$.data.entriesLeft").value(3))
                .andExpect(jsonPath("$.data.bosses[0].unlocked").value(true));
        mockMvc.perform(get("/api/v1/raids/rules")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dailyEntries").value(3));
        mockMvc.perform(post("/api/v1/raids/stonehead/start").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hits.length()").value(30));
        mockMvc.perform(post("/api/v1/raids/nobody/start").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theUnnamedBossTakesOneSwordPerPhase() {
        String u = "raid-phases";
        equip(u, "ember_legendary_04");
        equip(u, "thunder_legendary_04");
        equip(u, "jade_legendary_04");                                           // equipped last
        // 무명 opens after 성혼 stage 1
        var opened = new com.swordforge.domain.raid.RaidRecordEntity(u, "seonghon");
        opened.setHighestCleared(1);
        raidRecordRepository.save(opened);
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        long jade = save.equippedInstanceId();
        long ember = save.weapons().stream().filter(w -> w.weaponId().equals("ember_legendary_04")).findFirst().orElseThrow().instanceId();
        long thunder = save.weapons().stream().filter(w -> w.weaponId().equals("thunder_legendary_04")).findFirst().orElseThrow().instanceId();

        // the status offers the best swords for each phase
        var boss = raidService.status(u).bosses().get(7);
        Assertions.assertEquals(List.of("jade", "ember", "thunder"), boss.phases());
        Assertions.assertEquals(3, boss.phaseCandidates().size());
        Assertions.assertEquals(jade, boss.phaseCandidates().get(0).get(0).instanceId());
        Assertions.assertEquals(ember, boss.phaseCandidates().get(1).get(0).instanceId());
        Assertions.assertEquals(thunder, boss.phaseCandidates().get(2).get(0).instanceId());
        long weakHit = boss.phaseCandidates().get(0).get(0).hitDamage();
        Assertions.assertTrue(raidService.status(u).bosses().get(0).phaseCandidates().isEmpty());

        // bad line-ups are refused before an entry is used
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.start(u, "stonehead", List.of(jade)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> raidService.start(u, "mumyeong", List.of(jade, ember)));
        Assertions.assertThrows(RuntimeException.class, () -> raidService.start(u, "mumyeong", List.of(jade, ember, 999_999L)));
        Assertions.assertEquals(3, raidService.entriesLeft(u));

        // one sword: only the jade phase is a weakness
        RaidService.Start single = raidService.start(u, "mumyeong");
        Assertions.assertEquals(List.of(jade, jade, jade), single.phaseSwords().stream().map(RaidService.PhaseSword::instanceId).toList());
        Assertions.assertTrue(single.phaseSwords().get(1).hitDamage() < weakHit);
        // a sword for each phase: every phase hits the weakness
        RaidService.Start lined = raidService.start(u, "mumyeong", java.util.Arrays.asList(null, ember, thunder));
        Assertions.assertEquals(List.of(jade, ember, thunder), lined.phaseSwords().stream().map(RaidService.PhaseSword::instanceId).toList());
        Assertions.assertEquals("ember_legendary_04", lined.phaseSwords().get(1).weaponId());
        for (RaidRules.Hit hit : lined.hits()) {
            // each phase hits with its own sword (its options change the crit damage, so crits only need to be higher)
            long plain = lined.phaseSwords().get(hit.phase()).hitDamage();
            if (hit.crit()) Assertions.assertTrue(hit.damage() >= plain * 1.5 - 1);
            else Assertions.assertEquals(plain, hit.damage());
            Assertions.assertTrue(hit.weak() ? hit.tapDamage() >= plain * 1.5 - 1 : hit.tapDamage() == hit.damage());
        }
        Assertions.assertEquals(Set.of(0, 1, 2), lined.hits().stream().map(RaidRules.Hit::phase).collect(java.util.stream.Collectors.toSet()));
        long singleTotal = single.hits().stream().mapToLong(RaidRules.Hit::damage).sum();
        long linedTotal = lined.hits().stream().mapToLong(RaidRules.Hit::damage).sum();
        Assertions.assertTrue(linedTotal > singleTotal, linedTotal + " > " + singleTotal);

        // the finish replays the same line-up
        clock.advance(Duration.ofSeconds(31));
        RaidService.Finish finish = raidService.finish(u, lined.sessionId(), List.of());
        Assertions.assertEquals(linedTotal, finish.totalDamage());
    }

    private void equip(String userId, String weaponId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponStorageService.Added added = weaponStorageService.add(save, weaponId, "test");
        Map<String, Long> materials = new HashMap<>(save.materials());
        WeaponInstance plain = added.instance().withOptions(new ArrayList<>());
        playerSaveService.upsert(weaponStorageService.replace(added.save(), plain).withEquipped(plain.instanceId()).withMaterials(materials));
    }
}
