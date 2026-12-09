package com.swordforge;

import com.swordforge.application.item.SpecialItemCatalogService;
import com.swordforge.application.item.SpecialItemService;
import com.swordforge.application.lineage.LineageService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponInstance;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

/** plan/03 계열 해금 and the 13 new items (2026-12-08). */
@SpringBootTest
class LineageUnlockTests {

    @Autowired
    private LineageService lineageService;

    @Autowired
    private SpecialItemService specialItemService;

    @Autowired
    private SpecialItemCatalogService specialItemCatalogService;

    @Autowired
    private PlayerSaveService playerSaveService;

    @Test
    void emberSeedOpensTheLineageAndGivesItsStarter() {
        String userId = "lineage-ember";
        playerSaveService.getOrCreate(userId);
        specialItemService.grant(userId, "ember_seed", 1);

        LineageService.UnlockResult result = lineageService.unlock(userId, "ember");

        Assertions.assertEquals("ember_normal_01", result.starterWeaponId());
        Assertions.assertEquals(List.of("jade", "ember"), result.unlockedLineages());
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Assertions.assertFalse(save.specialItems().containsKey("ember_seed"));
        WeaponInstance starter = save.find(result.starterInstanceId()).orElseThrow();
        Assertions.assertTrue(starter.starter());
        // the jade sword stays equipped; both lineages have exactly one starter
        Assertions.assertEquals("jade_normal_01", save.currentWeaponId());
        Assertions.assertEquals(2, save.weapons().stream().filter(WeaponInstance::starter).count());

        var status = lineageService.status(userId);
        Assertions.assertEquals(List.of("jade", "ember", "thunder"), status.stream().map(LineageService.LineageStatus::id).toList());
        Assertions.assertTrue(status.stream().filter(s -> s.id().equals("ember")).findFirst().orElseThrow().unlocked());
        Assertions.assertFalse(status.stream().filter(s -> s.id().equals("thunder")).findFirst().orElseThrow().unlocked());
    }

    @Test
    void unlockNeedsTheSeedAndOnlyOnce() {
        String userId = "lineage-rules";
        playerSaveService.getOrCreate(userId);
        Assertions.assertThrows(IllegalArgumentException.class, () -> lineageService.unlock(userId, "thunder"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> lineageService.unlock(userId, "jade"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> lineageService.unlock(userId, "ember_seed"));

        specialItemService.grant(userId, "thunder_seed", 2);
        lineageService.unlock(userId, "thunder");
        Assertions.assertThrows(IllegalArgumentException.class, () -> lineageService.unlock(userId, "thunder"));
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).specialItems().get("thunder_seed"));
    }

    @Test
    void theNewItemsAreInTheCatalogAndBossItemsAreNotSold() {
        Assertions.assertEquals(19, specialItemCatalogService.findAll().size());
        Assertions.assertEquals("lineage_unlock", specialItemCatalogService.findById("ember_seed").effect());
        Assertions.assertEquals("rare", specialItemCatalogService.findById("refine_scroll_rare").scope());
        playerSaveService.getOrCreate("lineage-shop");
        for (String bossItem : List.of("awakening_scroll", "ember_seed", "sword_soul_essence", "form_select_ticket")) {
            IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                    () -> specialItemService.purchase("lineage-shop", bossItem, 1));
            Assertions.assertTrue(ex.getMessage().contains("not sold"), bossItem);
        }
    }

    @Test
    void dailyLimitStopsTheNextPurchase() {
        String userId = "item-daily-limit";
        playerSaveService.upsert(playerSaveService.getOrCreate(userId).withMaterials(java.util.Map.of("gold", 1_000_000L)));
        // 혼백 보존부: 1 per day
        specialItemService.purchase(userId, "soul_keeper_charm", 1);
        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> specialItemService.purchase(userId, "soul_keeper_charm", 1));
        Assertions.assertTrue(ex.getMessage().contains("daily purchase limit"));
        Assertions.assertEquals(1, specialItemService.boughtToday(userId, "soul_keeper_charm"));
        // 3 at once over a limit of 3 already used 1: rejected as a whole
        specialItemService.purchase(userId, "reroll_scroll", 1);
        Assertions.assertThrows(IllegalArgumentException.class, () -> specialItemService.purchase(userId, "reroll_scroll", 3));
        Assertions.assertEquals(1, playerSaveService.getOrCreate(userId).specialItems().get("reroll_scroll"));
    }
}
