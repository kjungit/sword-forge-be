package com.swordforge;

import com.swordforge.application.codex.CodexService;
import com.swordforge.application.form.FormService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** plan/02 도감: cells, rewards, milestones, permanent bonuses (2026-12-10). */
@SpringBootTest
@AutoConfigureMockMvc
class CodexTests {

    @Autowired private CodexService codexService;
    @Autowired private FormService formService;
    @Autowired private PlayerSaveService playerSaveService;
    @Autowired private WeaponCatalogService weaponCatalogService;
    @Autowired private MockMvc mockMvc;

    @Test
    void ownedSwordsAndRollsRegisterCells() {
        String u = "codex-register";
        playerSaveService.getOrCreate(u);
        CodexService.CodexStatus status = codexService.status(u);
        Assertions.assertEquals(80, status.lineages().get(0).total());
        Assertions.assertEquals(1, status.lineages().get(0).registered());      // the starter, base
        formService.roll(u, "jade_rare_02", "test", 0.95);                     // grand
        status = codexService.status(u);
        Assertions.assertEquals(2, status.lineages().get(0).registered());
        Assertions.assertTrue(status.entries().stream().anyMatch(e -> e.weaponId().equals("jade_rare_02") && e.form().equals("grand")));
        Assertions.assertEquals(2, status.claimable());
    }

    @Test
    void cellRewardsFollowTheForm() {
        String u = "codex-claim";
        playerSaveService.getOrCreate(u);
        CodexService.Claim base = codexService.claimEntry(u, "jade_normal_01", "base");
        Assertions.assertEquals(50, base.gold());                               // enhance cost 100 × 0.5
        Assertions.assertThrows(IllegalArgumentException.class, () -> codexService.claimEntry(u, "jade_normal_01", "base"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> codexService.claimEntry(u, "jade_normal_01", "refined"));

        formService.roll(u, "jade_normal_01", "test", 0.9);                    // refined
        CodexService.Claim refined = codexService.claimEntry(u, "jade_normal_01", "refined");
        Assertions.assertEquals(100, refined.gold());
        Assertions.assertEquals(1, refined.items().get("reroll_scroll"));
        PlayerSaveData save = playerSaveService.getOrCreate(u);
        Assertions.assertEquals(1, save.specialItems().get("reroll_scroll"));
    }

    @Test
    void milestonesAndFullLineageBonuses() {
        String u = "codex-full";
        playerSaveService.getOrCreate(u);
        Assertions.assertThrows(IllegalArgumentException.class, () -> codexService.claimMilestone(u, "jade_25"));
        int n = 0;
        for (WeaponDefinition weapon : weaponCatalogService.findByLineage("jade")) {
            for (String form : formService.formsFor(weapon.grade())) {
                codexService.register(u, weapon.id(), form);
                n++;
            }
        }
        Assertions.assertEquals(80, n);
        CodexService.CodexStatus status = codexService.status(u);
        Assertions.assertEquals(80, status.lineages().get(0).registered());
        Assertions.assertEquals(5.0, status.bonuses().idleGoldPercent());
        Assertions.assertEquals(27, status.bonuses().completedSwords());
        Assertions.assertEquals(8.1, status.bonuses().raidAttackPercent(), 1e-9);
        Assertions.assertTrue(status.bonuses().exchangeDiscountBundles().contains("jade_legendary"));

        CodexService.Claim quarter = codexService.claimMilestone(u, "jade_25");
        Assertions.assertEquals(2, quarter.items().get("option_lock_seal"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> codexService.claimMilestone(u, "jade_25"));

        // everything else at once: 80 cells + 50/75/100
        CodexService.Claim all = codexService.claimAll(u);
        Assertions.assertEquals(83, all.count());
        Assertions.assertEquals(1, all.items().get("form_select_ticket"));
        Assertions.assertEquals(1, all.items().get("legendary_protection_ticket"));
        Assertions.assertEquals(0, codexService.status(u).claimable());
        Assertions.assertThrows(IllegalArgumentException.class, () -> codexService.claimAll(u));
    }

    @Test
    void codexApi() throws Exception {
        String u = "codex-api";
        playerSaveService.getOrCreate(u);
        mockMvc.perform(get("/api/v1/codex").param("userId", u))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lineages[0].total").value(80))
                .andExpect(jsonPath("$.data.claimable").value(1));
        mockMvc.perform(post("/api/v1/codex/claim").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gold").value(50));
        mockMvc.perform(post("/api/v1/codex/claim").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + u + "\",\"milestoneId\":\"jade_25\"}"))
                .andExpect(status().isBadRequest());
    }
}
