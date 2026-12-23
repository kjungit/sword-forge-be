package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.option.EssenceService;
import com.swordforge.application.option.OptionCatalogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.enhance.EnhanceOutcome;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/03: 검혼 정수 on destruction, 혼백 보존부, 검혼 이식서 (2026-12-10). */
@SpringBootTest
@AutoConfigureMockMvc
class EssenceTests {

    private static final String ESSENCE = "sword_soul_essence";
    private static final String KEEPER = "soul_keeper_charm";
    private static final String GRAFT = "essence_graft_scroll";

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private WeaponStorageService weaponStorageService;

    @Autowired
    private EnhanceService enhanceService;

    @Autowired
    private EssenceService essenceService;

    @Autowired
    private OptionCatalogService optionCatalogService;

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aDestroyedSwordKeepsOneLineAtTheDropChance() {
        String userId = "essence-drop";
        WeaponInstance sword = equip(userId, "jade_normal_03", Map.of());

        EnhanceService.EnhanceResult kept = enhanceService.attempt(userId, sword.weaponId(), false, null, List.of(), false, 0.999, 0.0);
        Assertions.assertEquals(EnhanceOutcome.FAIL_DESTROYED, kept.outcome());
        Assertions.assertEquals(1, kept.essences().size());
        Assertions.assertEquals(OptionCatalogService.idOf(sword.options().get(0)), kept.essences().get(0).optionId());
        Assertions.assertFalse(kept.soulKeeperUsed());
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).specialItems().get(ESSENCE));

        WeaponInstance second = equip(userId, "jade_normal_03", Map.of());
        EnhanceService.EnhanceResult lost = enhanceService.attempt(userId, second.weaponId(), false, null, List.of(), false, 0.999, 0.99);
        Assertions.assertTrue(lost.essences().isEmpty());
        Assertions.assertEquals(1, essenceService.list(userId).size());
    }

    @Test
    void soulKeeperKeepsEveryLineAndIsSpentOnlyOnDestruction() {
        String userId = "essence-keeper";
        WeaponInstance legend = equip(userId, "jade_legendary_01", Map.of(KEEPER, 2));
        Assertions.assertEquals(3, legend.options().size());

        // a success does not spend the charm
        EnhanceService.EnhanceResult success = enhanceService.attempt(userId, legend.weaponId(), false, null, List.of(), true, 0.0, null);
        Assertions.assertEquals(EnhanceOutcome.SUCCESS, success.outcome());
        Assertions.assertFalse(success.soulKeeperUsed());
        Assertions.assertEquals(2, playerSaveService.getOrCreate(userId).specialItems().get(KEEPER));

        WeaponInstance now = playerSaveService.getOrCreate(userId).require(legend.instanceId());
        EnhanceService.EnhanceResult destroyed = enhanceService.attempt(userId, now.weaponId(), false, null, List.of(), true, 0.999, 0.99);
        Assertions.assertEquals(EnhanceOutcome.FAIL_DESTROYED, destroyed.outcome());
        Assertions.assertTrue(destroyed.soulKeeperUsed());
        // every line of the sword (3, or 4 when the success rolled grand or relic)
        Assertions.assertEquals(now.options().size(), destroyed.essences().size());
        Assertions.assertEquals("legendary", destroyed.essences().get(0).grade());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(1, after.specialItems().get(KEEPER));
        Assertions.assertEquals(now.options().size(), after.specialItems().get(ESSENCE));

        // asking for the charm without one is refused before anything happens
        String poor = "essence-keeper-none";
        WeaponInstance sword = equip(poor, "jade_normal_03", Map.of());
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> enhanceService.attempt(poor, sword.weaponId(), false, null, List.of(), true, 0.999, null));
    }

    @Test
    void graftingMovesKindRollAndLevelAndNeedsALineWhenFull() {
        String userId = "essence-graft";
        WeaponInstance source = equip(userId, "jade_normal_03", Map.of(GRAFT, 2));
        enhanceService.attempt(userId, source.weaponId(), false, null, List.of(), false, 0.999, 0.0);
        EssenceService.EssenceView essence = essenceService.list(userId).get(0);

        // the starter is a normal sword with its one line taken: a line to replace is required
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponInstance target = save.weapons().stream().filter(WeaponInstance::starter).findFirst().orElseThrow();
        Assertions.assertThrows(IllegalArgumentException.class, () -> essenceService.graft(userId, essence.essenceId(), target.instanceId(), null));

        var grafted = essenceService.graft(userId, essence.essenceId(), target.instanceId(), 0).sword();
        Map<String, Object> line = grafted.options().get(0);
        Assertions.assertEquals(essence.optionId(), OptionCatalogService.idOf(line));
        Assertions.assertEquals(optionCatalogService.valueOf(line, Grade.NORMAL), ((Number) line.get("value")).doubleValue());
        PlayerSaveData after = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(1, after.specialItems().get(GRAFT));
        Assertions.assertFalse(after.specialItems().containsKey(ESSENCE));
        Assertions.assertTrue(essenceService.list(userId).isEmpty());
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> essenceService.graft(userId, essence.essenceId(), target.instanceId(), 0));   // already used
    }

    @Test
    void essenceApiListsAndGrafts() throws Exception {
        String userId = "essence-api";
        WeaponInstance source = equip(userId, "jade_normal_03", Map.of(GRAFT, 1));
        enhanceService.attempt(userId, source.weaponId(), false, null, List.of(), false, 0.999, 0.0);
        String essenceId = essenceService.list(userId).get(0).essenceId();
        long starter = playerSaveService.getOrCreate(userId).weapons().stream().filter(WeaponInstance::starter)
                .findFirst().orElseThrow().instanceId();

        mockMvc.perform(get("/api/v1/options/essences").param("userId", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].grade").value("normal"));
        mockMvc.perform(post("/api/v1/options/graft").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"essenceId\":\"" + essenceId + "\",\"instanceId\":" + starter + ",\"line\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(1));
        mockMvc.perform(post("/api/v1/enhance/attempt").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"instanceId\":" + starter + ",\"useSoulKeeper\":true}"))
                .andExpect(status().isBadRequest());
    }

    /** Gives and equips a sword with plenty of gold and materials. */
    private WeaponInstance equip(String userId, String weaponId, Map<String, Integer> items) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponStorageService.Added added = weaponStorageService.add(save, weaponId, "test");
        Map<String, Long> materials = new HashMap<>(save.materials());
        materials.put("gold", 100_000_000_000_000L);
        Map<String, Integer> merged = new HashMap<>(save.specialItems());
        merged.putAll(items);
        PlayerSaveData next = playerSaveService.upsert(added.save().withEquipped(added.instance().instanceId())
                .withMaterials(materials).withSpecialItems(merged));
        return next.require(added.instance().instanceId());
    }
}
