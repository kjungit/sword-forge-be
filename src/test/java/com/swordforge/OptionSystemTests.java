package com.swordforge;

import com.swordforge.application.idle.IdleIncomeService;
import com.swordforge.application.option.OptionCatalogService;
import com.swordforge.application.option.OptionService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponInstance;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/03 검 옵션 7종 and 옵션 강화 규칙 (2026-12-09). */
@SpringBootTest
@AutoConfigureMockMvc
class OptionSystemTests {

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private WeaponStorageService weaponStorageService;

    @Autowired
    private OptionCatalogService optionCatalogService;

    @Autowired
    private OptionService optionService;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void everySwordGetsItsGradeLinesAndTheSameSaveKeepsTheSameOptions() {
        PlayerSaveData save = playerSaveService.getOrCreate("option-grant");
        WeaponInstance starter = save.require(save.equippedInstanceId());
        Assertions.assertEquals(1, starter.options().size());
        double value = ((Number) starter.options().get(0).get("value")).doubleValue();
        Assertions.assertTrue(value > 0);

        // a legendary sword: 3 lines, all different options, and normalizing again changes nothing
        PlayerSaveData withLegend = give(save, "jade_legendary_02");
        WeaponInstance legend = last(withLegend);
        Assertions.assertEquals(3, legend.options().size());
        Assertions.assertEquals(3, OptionCatalogService.idsOf(legend.options()).size());
        Assertions.assertEquals(legend.options(), last(weaponStorageService.normalize(withLegend)).options());
        for (Map<String, Object> line : legend.options()) {
            var range = optionCatalogService.find(OptionCatalogService.idOf(line)).ranges().get("legendary");
            double v = ((Number) line.get("value")).doubleValue();
            Assertions.assertTrue(v >= range.get(0) - 0.05 && v <= range.get(1) + 0.05, line.toString());
        }
    }

    @Test
    void evolvingRecalculatesTheValueForTheNewGrade() {
        Map<String, Object> line = Map.of("id", "keen", "roll", 0.5, "level", 0, "locked", false);
        Assertions.assertEquals(3.0, optionCatalogService.valueOf(line, Grade.NORMAL));      // 2~4
        Assertions.assertEquals(4.5, optionCatalogService.valueOf(line, Grade.RARE));        // 3~6
        // +10 doubles the value
        Map<String, Object> maxed = Map.of("id", "keen", "roll", 0.5, "level", 10, "locked", false);
        Assertions.assertEquals(6.0, optionCatalogService.valueOf(maxed, Grade.NORMAL));

        PlayerSaveData save = playerSaveService.getOrCreate("option-evolve");
        WeaponInstance sword = save.require(save.equippedInstanceId());
        double roll = OptionCatalogService.rollOf(sword.options().get(0));
        PlayerSaveData evolved = playerSaveService.upsert(weaponStorageService.replace(save, sword.withWeaponId("jade_epic_01")));
        WeaponInstance after = evolved.require(sword.instanceId());
        // the first line keeps its roll with the epic range, and a second line fills the epic count
        Assertions.assertEquals(2, after.options().size());
        Assertions.assertEquals(roll, OptionCatalogService.rollOf(after.options().get(0)));
        Assertions.assertEquals(optionCatalogService.valueOf(after.options().get(0), Grade.EPIC),
                ((Number) after.options().get(0).get("value")).doubleValue());
    }

    @Test
    void refineSpendsTheScrollAndMaterialAndFollowsTheLevelRules() {
        String userId = "option-refine";
        PlayerSaveData save = stock(playerSaveService.getOrCreate(userId), Map.of("refine_scroll_normal", 5));
        long id = save.equippedInstanceId();

        OptionService.RefineResult up = optionService.refine(userId, id, 0, 0.0);
        Assertions.assertTrue(up.success());
        Assertions.assertEquals(1, up.levelAfter());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(4, after.specialItems().get("refine_scroll_normal"));
        Assertions.assertEquals(98L, after.materials().get("cracked_iron_piece"));     // +0 → +1 costs 2

        // a fail below +7 keeps the level
        OptionService.RefineResult kept = optionService.refine(userId, id, 0, 0.999);
        Assertions.assertFalse(kept.success());
        Assertions.assertEquals(1, kept.levelAfter());

        // a fail from +7 drops one level
        setLevel(userId, id, 7);
        OptionService.RefineResult dropped = optionService.refine(userId, id, 0, 0.999);
        Assertions.assertEquals(6, dropped.levelAfter());
        Assertions.assertEquals(0.5, dropped.successRate());

        setLevel(userId, id, 10);
        Assertions.assertThrows(IllegalArgumentException.class, () -> optionService.refine(userId, id, 0, 0.0));
        Assertions.assertThrows(IllegalArgumentException.class, () -> optionService.refine(userId, id, 3, 0.0));
        // the scroll must match the grade: a rare scroll does nothing for a normal sword
        setLevel(userId, id, 0);
        PlayerSaveData noNormal = playerSaveService.getOrCreate(userId);
        playerSaveService.upsert(noNormal.withSpecialItems(Map.of("refine_scroll_rare", 3)));
        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> optionService.refine(userId, id, 0, 0.0));
        Assertions.assertTrue(ex.getMessage().contains("refine_scroll_normal"));
    }

    @Test
    void rerollKeepsLockedLinesAndLevelsAndLockNeedsASeal() {
        String userId = "option-reroll";
        PlayerSaveData save = give(playerSaveService.getOrCreate(userId), "jade_legendary_01");
        long id = last(save).instanceId();
        stock(save, Map.of("reroll_scroll", 1, "option_lock_seal", 2));
        setLevel(userId, id, 4);    // line 0 at +4

        var locked = optionService.lock(userId, id, 1, true).sword();
        Assertions.assertTrue(OptionCatalogService.lockedOf(locked.options().get(1)));
        Map<String, Object> kept = locked.options().get(1);
        optionService.lock(userId, id, 2, true);
        // two of three locked: the last one must stay unlocked
        Assertions.assertThrows(IllegalArgumentException.class, () -> optionService.lock(userId, id, 0, true));
        Assertions.assertFalse(playerSaveService.getOrCreate(userId).specialItems().containsKey("option_lock_seal"));

        var rerolled = optionService.reroll(userId, id).sword();
        Assertions.assertEquals(kept, rerolled.options().get(1));
        Assertions.assertEquals(4, OptionCatalogService.levelOf(rerolled.options().get(0)));
        Assertions.assertEquals(3, OptionCatalogService.idsOf(rerolled.options()).size());
        Assertions.assertThrows(IllegalArgumentException.class, () -> optionService.reroll(userId, id));   // no scroll

        // unlocking is free
        var unlocked = optionService.lock(userId, id, 2, false).sword();
        Assertions.assertFalse(OptionCatalogService.lockedOf(unlocked.options().get(2)));
    }

    @Test
    void awakeningAddsALineUpToTheGradeMaximum() {
        // a rare sword that rolled one line
        String userId = null;
        for (int i = 0; userId == null; i++) {
            String candidate = "option-awaken-" + i;
            PlayerSaveData save = playerSaveService.getOrCreate(candidate);
            if (optionCatalogService.startingLines(candidate, save.nextInstanceId(), Grade.RARE) == 1) {
                userId = candidate;
            }
        }
        PlayerSaveData save = give(playerSaveService.getOrCreate(userId), "jade_rare_03");
        long id = last(save).instanceId();
        Assertions.assertEquals(1, last(save).options().size());
        stock(save, Map.of("awakening_scroll", 2));

        var awakened = optionService.awaken(userId, id).sword();
        Assertions.assertEquals(2, awakened.options().size());
        Assertions.assertEquals(2, OptionCatalogService.idsOf(awakened.options()).size());
        String finalUser = userId;
        Assertions.assertThrows(IllegalArgumentException.class, () -> optionService.awaken(finalUser, id));
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).specialItems().get("awakening_scroll"));
    }

    @Test
    void idleGoldUsesTheAttackAndGoldOptions() {
        Assertions.assertEquals(1800, IdleIncomeService.goldWithOptions(18, 1, 100, 0, 0));
        // attack 18 × 1.10 = 19.8 → 19 per strike, then gold +5%
        Assertions.assertEquals((long) Math.floor(1900 * 1.05), IdleIncomeService.goldWithOptions(18, 1, 100, 10, 5));
    }

    @Test
    void optionApiShowsTheTableAndTheNextRefine() throws Exception {
        String userId = "option-api";
        PlayerSaveData save = stock(playerSaveService.getOrCreate(userId), Map.of("refine_scroll_normal", 1));
        mockMvc.perform(get("/api/v1/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.options.length()").value(7))
                .andExpect(jsonPath("$.data.refine.successRates[9]").value(0.3));
        mockMvc.perform(get("/api/v1/options/sword").param("userId", userId).param("instanceId", String.valueOf(save.equippedInstanceId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(1))
                .andExpect(jsonPath("$.data.lines[0].next.successRate").value(0.9))
                .andExpect(jsonPath("$.data.lines[0].next.scrollId").value("refine_scroll_normal"))
                .andExpect(jsonPath("$.data.maxLines").value(1))
                .andExpect(jsonPath("$.data.canLockMore").value(false));
        mockMvc.perform(post("/api/v1/options/refine").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"instanceId\":" + save.equippedInstanceId() + ",\"line\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.levelBefore").value(0));
        mockMvc.perform(post("/api/v1/options/reroll").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"instanceId\":" + save.equippedInstanceId() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    private PlayerSaveData give(PlayerSaveData save, String weaponId) {
        return playerSaveService.upsert(weaponStorageService.add(save, weaponId, "test").save());
    }

    private static WeaponInstance last(PlayerSaveData save) {
        return save.weapons().stream().max((a, b) -> Long.compare(a.instanceId(), b.instanceId())).orElseThrow();
    }

    private PlayerSaveData stock(PlayerSaveData save, Map<String, Integer> items) {
        Map<String, Long> materials = new HashMap<>(save.materials());
        materials.put("cracked_iron_piece", 100L);
        return playerSaveService.upsert(save.withSpecialItems(items).withMaterials(materials));
    }

    private void setLevel(String userId, long instanceId, int level) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponInstance sword = save.require(instanceId);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> line : sword.options()) {
            lines.add(new LinkedHashMap<>(line));
        }
        lines.get(0).put("level", level);
        playerSaveService.upsert(weaponStorageService.replace(save, sword.withOptions(lines)));
    }
}
