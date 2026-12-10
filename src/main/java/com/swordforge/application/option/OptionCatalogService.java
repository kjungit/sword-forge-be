package com.swordforge.application.option;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.minigame.SeededRandom;
import com.swordforge.domain.option.SwordOptionCatalog;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponIds;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleSupplier;

/**
 * Sword option rules (plan/03 검 옵션 7종). A line is stored as {@code {id, roll, level, locked}}; its value is
 * {@code (min + roll × (max − min)) × (1 + levelStep × level)} of the sword's current grade, so evolving a sword
 * recalculates every line to the new grade's range. {@link #value} adds the computed {@code value} to each line.
 */
@Service
public class OptionCatalogService {

    public static final String ID = "id";
    public static final String ROLL = "roll";
    public static final String LEVEL = "level";
    public static final String LOCKED = "locked";
    public static final String VALUE = "value";

    private final ObjectMapper objectMapper;
    private final com.swordforge.application.form.FormService formService;
    private SwordOptionCatalog catalog;
    private Map<String, SwordOptionCatalog.Definition> byId = Map.of();

    public OptionCatalogService(ObjectMapper objectMapper, com.swordforge.application.form.FormService formService) {
        this.objectMapper = objectMapper;
        this.formService = formService;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/sword_options.json").getInputStream()) {
            catalog = objectMapper.readValue(in, SwordOptionCatalog.class);
            LinkedHashMap<String, SwordOptionCatalog.Definition> indexed = new LinkedHashMap<>();
            for (SwordOptionCatalog.Definition definition : catalog.options()) {
                if (indexed.put(definition.id(), definition) != null) {
                    throw new IllegalStateException("duplicate sword option id: " + definition.id());
                }
            }
            byId = Map.copyOf(indexed);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load sword options", ex);
        }
    }

    public SwordOptionCatalog catalog() {
        return catalog;
    }

    public SwordOptionCatalog.Definition find(String optionId) {
        SwordOptionCatalog.Definition definition = byId.get(optionId);
        if (definition == null) {
            throw new IllegalArgumentException("unknown sword option: " + optionId);
        }
        return definition;
    }

    public int maxLines(Grade grade) {
        return catalog.lineCounts().get(grade.code()).max();
    }

    /** Grand and relic forms hold one more line than the grade (plan/02). */
    public int maxLines(Grade grade, String form) {
        return maxLines(grade) + formService.form(form).extraOptionLines();
    }

    /** How many lines a sword of this grade starts with; the rare 1~2 roll is fixed per (player, sword). */
    public int startingLines(String userId, long instanceId, Grade grade) {
        SwordOptionCatalog.LineCount count = catalog.lineCounts().get(grade.code());
        if (count.min() == count.max()) {
            return count.min();
        }
        SeededRandom random = new SeededRandom(seed(userId, instanceId, "lines:" + grade.code()));
        return random.nextDouble() < catalog.rareSecondLineChance() ? count.max() : count.min();
    }

    /**
     * Fills a sword up to its starting line count (granting on acquire / evolution). Deterministic per player,
     * sword and slot, so normalizing the same save twice gives the same options. Never removes lines.
     */
    public List<Map<String, Object>> fill(String userId, long instanceId, String weaponId, List<Map<String, Object>> lines) {
        return fill(userId, instanceId, weaponId, WeaponInstanceForms.BASE, lines);
    }

    /** Fill with the form's extra starting line (grand, relic). */
    public List<Map<String, Object>> fill(String userId, long instanceId, String weaponId, String form, List<Map<String, Object>> lines) {
        Grade grade = gradeOf(weaponId);
        int extra = formService.form(form).extraOptionLines();
        int target = Math.min(startingLines(userId, instanceId, grade) + extra, maxLines(grade, form));
        List<Map<String, Object>> result = new ArrayList<>(lines);
        for (int slot = result.size(); slot < target; slot++) {
            SeededRandom random = new SeededRandom(seed(userId, instanceId, "slot:" + slot));
            result.add(newLine(WeaponIds.lineageOf(weaponId), idsOf(result), random::nextDouble, 0));
        }
        return result;
    }

    /** A new line with a weighted option id (affinity ×affinityWeight, no repeats on one sword). */
    public Map<String, Object> newLine(String lineage, Set<String> taken, DoubleSupplier random, int level) {
        List<SwordOptionCatalog.Definition> pool = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        double total = 0;
        for (SwordOptionCatalog.Definition definition : catalog.options()) {
            if (taken.contains(definition.id())) {
                continue;
            }
            double weight = definition.affinity().contains(lineage) ? catalog.affinityWeight() : 1.0;
            pool.add(definition);
            weights.add(weight);
            total += weight;
        }
        if (pool.isEmpty()) {
            throw new IllegalStateException("no option left to roll");
        }
        double pick = random.getAsDouble() * total;
        SwordOptionCatalog.Definition chosen = pool.get(pool.size() - 1);
        for (int i = 0; i < pool.size(); i++) {
            pick -= weights.get(i);
            if (pick < 0) {
                chosen = pool.get(i);
                break;
            }
        }
        Map<String, Object> line = new LinkedHashMap<>();
        line.put(ID, chosen.id());
        line.put(ROLL, Math.round(random.getAsDouble() * 1000) / 1000.0);
        line.put(LEVEL, level);
        line.put(LOCKED, false);
        return line;
    }

    /** Value of a line on a base-form sword of this grade, one decimal. */
    public double valueOf(Map<String, Object> line, Grade grade) {
        return valueOf(line, grade, WeaponInstanceForms.BASE);
    }

    /** Value of a line: refined swords widen the range by optionRangeBonus (+20%). */
    public double valueOf(Map<String, Object> line, Grade grade, String form) {
        SwordOptionCatalog.Definition definition = find(idOf(line));
        List<Double> range = definition.ranges().get(grade.code());
        double base = range.get(0) + rollOf(line) * (range.get(1) - range.get(0));
        double formBonus = 1 + formService.form(form).optionRangeBonus();
        return Math.round(base * formBonus * (1 + catalog.levelStep() * levelOf(line)) * 10) / 10.0;
    }

    public List<Map<String, Object>> value(String weaponId, List<Map<String, Object>> lines) {
        return value(weaponId, WeaponInstanceForms.BASE, lines);
    }

    /** Lines with their computed value for this sword's grade and form (and unknown option ids dropped). */
    public List<Map<String, Object>> value(String weaponId, String form, List<Map<String, Object>> lines) {
        Grade grade = gradeOf(weaponId);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> line : lines) {
            if (!byId.containsKey(idOf(line))) {
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            copy.put(ID, idOf(line));
            copy.put(ROLL, rollOf(line));
            copy.put(LEVEL, levelOf(line));
            copy.put(LOCKED, lockedOf(line));
            copy.put(VALUE, valueOf(copy, grade, form));
            result.add(copy);
        }
        return result;
    }

    /** Sum of one effect over a sword's lines (e.g. idle_gold_percent). */
    public double total(String weaponId, List<Map<String, Object>> lines, String effect) {
        return total(weaponId, WeaponInstanceForms.BASE, lines, effect);
    }

    public double total(String weaponId, String form, List<Map<String, Object>> lines, String effect) {
        Grade grade = gradeOf(weaponId);
        double sum = 0;
        for (Map<String, Object> line : lines) {
            SwordOptionCatalog.Definition definition = byId.get(idOf(line));
            if (definition != null && definition.effect().equals(effect)) {
                sum += valueOf(line, grade, form);
            }
        }
        return sum;
    }

    public static String idOf(Map<String, Object> line) {
        return String.valueOf(line.get(ID));
    }

    public static double rollOf(Map<String, Object> line) {
        Object value = line.get(ROLL);
        return value instanceof Number number ? Math.max(0, Math.min(1, number.doubleValue())) : 0.0;
    }

    public static int levelOf(Map<String, Object> line) {
        Object value = line.get(LEVEL);
        return value instanceof Number number ? number.intValue() : 0;
    }

    public static boolean lockedOf(Map<String, Object> line) {
        return Boolean.TRUE.equals(line.get(LOCKED));
    }

    public static Set<String> idsOf(List<Map<String, Object>> lines) {
        Set<String> ids = new HashSet<>();
        for (Map<String, Object> line : lines) {
            ids.add(idOf(line));
        }
        return ids;
    }

    private static Grade gradeOf(String weaponId) {
        return Grade.from(WeaponIds.slotOf(weaponId).split("_")[0]);
    }

    private static final class WeaponInstanceForms {
        static final String BASE = com.swordforge.domain.weapon.WeaponInstance.FORM_BASE;
    }

    private static long seed(String userId, long instanceId, String salt) {
        long h = 1125899906842597L;
        for (char c : (userId + "|" + instanceId + "|" + salt).toCharArray()) {
            h = 31 * h + c;
        }
        return h;
    }
}
