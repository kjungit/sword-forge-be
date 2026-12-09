package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.form.FormService;
import com.swordforge.application.option.OptionCatalogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.shop.WeaponPurchaseService;
import com.swordforge.application.weapon.WeaponDismantleService;
import com.swordforge.application.weapon.WeaponInventoryService;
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
import org.springframework.test.web.servlet.MockMvc;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/02 형태 등급: rolls, pity, form effects (2026-12-10). */
@SpringBootTest
@AutoConfigureMockMvc
class FormTests {

    @Autowired private FormService formService;
    @Autowired private OptionCatalogService optionCatalogService;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private WeaponStorageService weaponStorageService;
    @Autowired private EnhanceService enhanceService;
    @Autowired private WeaponPurchaseService weaponPurchaseService;
    @Autowired private WeaponDismantleService weaponDismantleService;
    @Autowired private WeaponInventoryService weaponInventoryService;
    @Autowired private MockMvc mockMvc;

    @Test
    void rollsFollowTheGradeTable() {
        String u = "form-table";
        Assertions.assertEquals("base", formService.roll(u, "jade_normal_02", "test", 0.5));
        Assertions.assertEquals("refined", formService.roll(u, "jade_normal_02", "test", 0.9));
        Assertions.assertEquals("grand", formService.roll(u, "jade_rare_02", "test", 0.95));
        Assertions.assertEquals("relic", formService.roll(u, "jade_epic_02", "test", 0.99));
        Assertions.assertEquals(List.of("base", "refined"), formService.formsFor(Grade.NORMAL));
        Assertions.assertEquals(List.of("base", "refined", "grand", "relic"), formService.formsFor(Grade.LEGENDARY));
    }

    @Test
    void grandPityAfterTwentyAndRelicPityAfterForty() {
        String u = "form-pity";
        // normal rolls never count toward pity
        for (int i = 0; i < 30; i++) formService.roll(u, "jade_normal_02", "test", 0.0);
        Assertions.assertEquals(0, formService.pity(u).sinceGrand());

        for (int i = 0; i < 19; i++) Assertions.assertEquals("base", formService.roll(u, "jade_rare_02", "test", 0.0));
        Assertions.assertEquals("grand", formService.roll(u, "jade_rare_02", "test", 0.0));
        Assertions.assertEquals(0, formService.pity(u).sinceGrand());
        Assertions.assertTrue(formService.history(u, 1).get(0).isPity());

        // epic: grand at every 20th miss, relic at the 40th roll without a relic
        String e = "form-pity-relic";
        String last = null;
        for (int i = 1; i <= 40; i++) {
            last = formService.roll(e, "jade_epic_02", "test", 0.0);
            if (i == 20) Assertions.assertEquals("grand", last);
        }
        Assertions.assertEquals("relic", last);
        Assertions.assertEquals(0, formService.pity(e).sinceRelic());
    }

    @Test
    void refinedWidensTheRangeAndGrandHoldsOneMoreLine() {
        Map<String, Object> line = Map.of("id", "keen", "roll", 0.5, "level", 0, "locked", false);
        Assertions.assertEquals(3.0, optionCatalogService.valueOf(line, Grade.NORMAL, "base"));
        Assertions.assertEquals(3.6, optionCatalogService.valueOf(line, Grade.NORMAL, "refined"));
        Assertions.assertEquals(2, optionCatalogService.maxLines(Grade.RARE, "base"));
        Assertions.assertEquals(3, optionCatalogService.maxLines(Grade.RARE, "grand"));
        Assertions.assertEquals(4, optionCatalogService.maxLines(Grade.LEGENDARY, "relic"));

        String u = "form-lines";
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        WeaponStorageService.Added added = weaponStorageService.add(save, "jade_legendary_01", "test");
        PlayerSaveData next = playerSaveService.upsert(weaponStorageService.replace(added.save(), added.instance().withForm("relic")));
        Assertions.assertEquals(4, next.require(added.instance().instanceId()).options().size());
        // a form the grade cannot have reads as base
        WeaponInstance starter = next.require(next.equippedInstanceId());
        PlayerSaveData bad = playerSaveService.upsert(weaponStorageService.replace(next, starter.withForm("relic")));
        Assertions.assertEquals("base", bad.require(starter.instanceId()).form());
    }

    @Test
    void relicKeepsTheSwordOnTheFirstTwoPointsOfFailure() {
        String u = "form-relic-enhance";
        WeaponInstance sword = equip(u, "jade_epic_02", "relic");
        var preview = enhanceService.preview(u, sword.weaponId(), false);
        Assertions.assertEquals(Math.max(0, preview.failChance() - 0.02), preview.destroyChance(), 1e-9);

        double threshold = preview.adjustedSuccessRate();
        EnhanceService.EnhanceResult kept = enhanceService.attempt(u, sword.weaponId(), false, null, List.of(), false, threshold + 0.01, null);
        Assertions.assertEquals(EnhanceOutcome.PROTECTED_FAIL, kept.outcome());
        Assertions.assertFalse(kept.protectionUsed());
        EnhanceService.EnhanceResult broken = enhanceService.attempt(u, sword.weaponId(), false, null, List.of(), false, 0.999, 0.99);
        Assertions.assertEquals(EnhanceOutcome.FAIL_DESTROYED, broken.outcome());
    }

    @Test
    void enhanceSuccessRollsTheNextForm() {
        String u = "form-enhance";
        WeaponInstance sword = equip(u, "jade_normal_03", "refined");
        EnhanceService.EnhanceResult result = enhanceService.attempt(u, sword.weaponId(), false, 0.0);
        Assertions.assertEquals(EnhanceOutcome.SUCCESS, result.outcome());
        Assertions.assertEquals("enhance", formService.history(u, 1).get(0).getSource());
        Assertions.assertEquals(formService.history(u, 1).get(0).getForm(), result.weapon().form());
    }

    @Test
    void formSelectTicketChoosesTheExchangeForm() {
        String u = "form-ticket";
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        Map<String, Long> materials = new HashMap<>();
        for (String id : List.of("gold", "cracked_iron_piece", "cold_ember_powder", "blue_black_jade_fragment", "grudge_iron_dust",
                "cracked_soul_stone", "abyss_trace", "black_jade_heart", "sealed_stardust", "cataclysm_remnant", "evolution_fixed_stone")) {
            materials.put(id, 1_000_000_000L);
        }
        playerSaveService.upsert(save.withMaterials(materials).withSpecialItems(Map.of("form_select_ticket", 1))
                .withProgress(List.of("jade_rare_02"), List.of("jade_normal_01", "jade_rare_02"), "jade_rare_02"));

        Assertions.assertThrows(IllegalArgumentException.class, () -> weaponPurchaseService.purchase(u, "jade_rare_02", "relic"));
        WeaponPurchaseService.PurchaseResult result = weaponPurchaseService.purchase(u, "jade_rare_02", "grand");
        Assertions.assertEquals("grand", result.form());
        PlayerSaveData after = playerSaveService.getOrCreate(u);
        Assertions.assertEquals("grand", after.require(result.instanceId()).form());
        Assertions.assertFalse(after.specialItems().containsKey("form_select_ticket"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> weaponPurchaseService.purchase(u, "jade_rare_02", "grand"));
        // without a ticket the form is rolled
        String rolled = weaponPurchaseService.purchase(u, "jade_rare_02").form();
        Assertions.assertTrue(formService.formsFor(Grade.RARE).contains(rolled));
    }

    @Test
    void dismantleMultipliesByTheForm() {
        String u = "form-dismantle";
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        WeaponStorageService.Added a = weaponStorageService.add(save, "jade_epic_02", "test");
        WeaponStorageService.Added b = weaponStorageService.add(a.save(), "jade_epic_02", "test");
        playerSaveService.upsert(weaponStorageService.replace(b.save(), b.instance().withForm("relic")));
        var base = weaponDismantleService.dismantleInstances(u, List.of(a.instance().instanceId())).gainedMaterials();
        var relic = weaponDismantleService.dismantleInstances(u, List.of(b.instance().instanceId())).gainedMaterials();
        Assertions.assertFalse(base.isEmpty());
        for (var entry : base.entrySet()) {
            Assertions.assertEquals(entry.getValue() * 2, relic.get(entry.getKey()), entry.getKey());
        }
    }

    @Test
    void restartRollsTheStarterForm() throws Exception {
        String u = "form-restart";
        playerSaveService.getOrCreate(u);
        PlayerSaveData after = weaponInventoryService.restart(u, "jade");
        Assertions.assertEquals("restart", formService.history(u, 1).get(0).getSource());
        Assertions.assertEquals(formService.history(u, 1).get(0).getForm(), after.require(after.equippedInstanceId()).form());

        mockMvc.perform(get("/api/v1/forms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chances.rare.grand").value(0.06))
                .andExpect(jsonPath("$.data.pity.relicMisses").value(40));
        mockMvc.perform(get("/api/v1/forms/history").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].source").value("restart"));
    }

    private WeaponInstance equip(String userId, String weaponId, String form) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponStorageService.Added added = weaponStorageService.add(save, weaponId, "test");
        Map<String, Long> materials = new HashMap<>(save.materials());
        materials.put("gold", 100_000_000_000_000L);
        PlayerSaveData next = playerSaveService.upsert(weaponStorageService.replace(added.save(), added.instance().withForm(form))
                .withEquipped(added.instance().instanceId()).withMaterials(materials));
        return next.require(added.instance().instanceId());
    }
}
