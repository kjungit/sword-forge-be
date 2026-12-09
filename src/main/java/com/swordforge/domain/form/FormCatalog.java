package com.swordforge.domain.form;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/** data/forms.json: the four sword forms, roll chances per grade and pity (plan/02 형태 등급, draft). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FormCatalog(List<Form> forms, Map<String, Map<String, Double>> chances, Pity pity) {

    public record Form(String id, String nameKo, double optionRangeBonus, int extraOptionLines, double raidAttackPercent,
                       double destroyReduction, double dismantleMultiplier) {
    }

    /** grandMisses: the roll after this many rare+ rolls without grand or relic is grand; relicMisses likewise (epic+). */
    public record Pity(int grandMisses, int relicMisses) {
    }
}
