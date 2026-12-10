package com.swordforge.domain.codex;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/** data/codex.json (plan/02 도감 보상, draft). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CodexRewards(
        Map<String, EntryReward> entryRewards,
        List<Milestone> lineageMilestones,
        double swordCompleteRaidAttackPercent,
        double gradeBundleExchangeDiscount,
        Caps caps
) {
    public record EntryReward(double goldCostMultiplier, Map<String, Integer> items) {
    }

    public record Milestone(int percent, Map<String, Integer> items, Double idleGoldPercent) {
    }

    public record Caps(double raidAttackPercent, double idleGoldPercent) {
    }
}
