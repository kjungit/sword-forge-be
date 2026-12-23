package com.swordforge.domain.raid;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/** data/raids.json (plan/04 레이드, draft). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RaidCatalog(
        int dailyEntries,
        int battleSeconds,
        int hitsPerSecond,
        int hpPerRefAttack,
        double stageHpGrowth,
        double critChance,
        double critDamage,
        double weaknessBonus,
        int weakPointEverySeconds,
        int weakPointWindowMs,
        List<Double> chestThresholds,
        int chestsPerKill,
        int maxChests,
        double chestStageScale,
        int weeklyMultiplier,
        int milestoneEvery,
        double plainFirstClearChestGold,
        int sessionMinutes,
        List<Boss> bosses
) {
    public record Boss(String id, String nameKo, String titleKo, int region, String refSlot, String weakness,
                       List<String> phases, Chest chest, Rewards firstClearRewards, Rewards milestoneRewards) {
    }

    public record Chest(double goldCostMultiplier, Map<String, Integer> materials, Map<String, Double> itemChances) {
    }

    public record Rewards(Map<String, Integer> items) {
    }
}
