package com.swordforge.domain.option;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/** data/sword_options.json: the 7 sword options and the option enhance rules (plan/03, draft). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SwordOptionCatalog(
        Map<String, LineCount> lineCounts,
        double rareSecondLineChance,
        double affinityWeight,
        int maxLevel,
        double levelStep,
        Refine refine,
        Essence essence,
        List<Definition> options
) {
    /** Destruction keeps one line as 검혼 정수 at dropChance; with the soul keeper charm, every line. */
    public record Essence(double dropChance, String soulKeeperItemId, String graftItemId, String essenceItemId) {
    }

    public record LineCount(int min, int max) {
    }

    /** successRates[i] / materialAmounts[i]: trying +i → +(i+1). */
    public record Refine(
            List<Double> successRates,
            int dropOnFailFromLevel,
            List<Integer> materialAmounts,
            Map<String, RefineCost> byGrade
    ) {
    }

    public record RefineCost(String scrollId, String materialId) {
    }

    /** ranges: grade code → [min, max] of the value at +0. */
    public record Definition(
            String id,
            String nameKo,
            String effect,
            String unit,
            List<String> affinity,
            Map<String, List<Double>> ranges
    ) {
    }
}
