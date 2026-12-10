package com.swordforge.application.option;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.minigame.SeededRandom;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.option.SwordOptionCatalog;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Option actions on one sword (plan/03 옵션 강화 규칙). The server rolls every chance.
 * <ul>
 *   <li>refine: one line +1 with the grade's refine scroll and material. Fails keep the level up to +6 and
 *       drop one level from +7; the sword is never destroyed.</li>
 *   <li>reroll: 혼돈 재련서 rerolls every unlocked line (option and roll), levels stay.</li>
 *   <li>lock: 봉인 각인석 fixes one line for rerolls; at least one line stays unlocked. Unlocking is free.</li>
 *   <li>awaken: 각성 주문서 adds a line, up to the grade's maximum.</li>
 * </ul>
 */
@Service
public class OptionService {

    public static final String REROLL_SCROLL = "reroll_scroll";
    public static final String LOCK_SEAL = "option_lock_seal";
    public static final String AWAKENING_SCROLL = "awakening_scroll";

    private final PlayerSaveService playerSaveService;
    private final WeaponStorageService weaponStorageService;
    private final OptionCatalogService optionCatalogService;
    private final EconomyLogService economyLogService;
    private final SecureRandom random = new SecureRandom();

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.forge.FacilityService facilityService;

    public OptionService(
            PlayerSaveService playerSaveService,
            WeaponStorageService weaponStorageService,
            OptionCatalogService optionCatalogService,
            EconomyLogService economyLogService
    ) {
        this.playerSaveService = playerSaveService;
        this.weaponStorageService = weaponStorageService;
        this.optionCatalogService = optionCatalogService;
        this.economyLogService = economyLogService;
    }

    /** Refine scroll, material and chance for the next level of one line. */
    /** The quote with this player's 천근 모루 added to the chance. */
    public RefineQuote quote(String userId, String weaponId, int level) {
        RefineQuote q = quote(weaponId, level);
        if (q == null) {
            return null;
        }
        return new RefineQuote(q.levelBefore(), q.levelAfter(), Math.min(1.0, q.successRate() + facilityService.refineBonus(userId)),
                q.scrollId(), q.materialId(), q.materialAmount(), q.dropsOnFail());
    }

    public RefineQuote quote(String weaponId, int level) {
        SwordOptionCatalog catalog = optionCatalogService.catalog();
        if (level >= catalog.maxLevel()) {
            return null;
        }
        Grade grade = gradeOf(weaponId);
        SwordOptionCatalog.RefineCost cost = catalog.refine().byGrade().get(grade.code());
        return new RefineQuote(level, level + 1, catalog.refine().successRates().get(level), cost.scrollId(),
                cost.materialId(), catalog.refine().materialAmounts().get(level),
                level >= catalog.refine().dropOnFailFromLevel());
    }

    @Transactional
    public RefineResult refine(String userId, long instanceId, int line, Double rollOverride) {
        double roll = rollOverride != null ? rollOverride : random.nextDouble();
        Holder<RefineResult> result = new Holder<>();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance sword = save.require(instanceId);
            List<Map<String, Object>> lines = copy(sword.options());
            Map<String, Object> target = lineAt(lines, line);
            int level = OptionCatalogService.levelOf(target);
            RefineQuote quote = quote(userId, sword.weaponId(), level);
            if (quote == null) {
                throw new IllegalArgumentException("option line is already at the max level");
            }
            Map<String, Integer> items = spendItem(save.specialItems(), quote.scrollId());
            Map<String, Long> materials = PlayerSaveService.deductMaterials(save.materials(),
                    Map.of(quote.materialId(), (long) quote.materialAmount()));
            boolean success = roll < quote.successRate();
            int after = success ? level + 1 : quote.dropsOnFail() ? level - 1 : level;
            target.put(OptionCatalogService.LEVEL, after);
            result.value = new RefineResult(userId, instanceId, line, OptionCatalogService.idOf(target), success,
                    level, after, quote.successRate(), roll, null);
            return weaponStorageService.replace(save.withSpecialItems(items).withMaterials(materials),
                    sword.withOptions(lines));
        });
        RefineResult r = result.value;
        RefineQuote quote = quote(updated.require(instanceId).weaponId(), r.levelBefore());
        economyLogService.logSpecialItemDeltas(userId, "option_refine", String.valueOf(instanceId),
                Map.of(quote.scrollId(), -1), updated.specialItems(), details(r.optionId(), line, r.levelBefore(), r.levelAfter()));
        economyLogService.logMaterialDeltas(userId, "option_refine", String.valueOf(instanceId),
                Map.of(quote.materialId(), -(long) quote.materialAmount()), updated.materials(),
                details(r.optionId(), line, r.levelBefore(), r.levelAfter()));
        return r.withSword(updated.require(instanceId));
    }

    @Transactional
    public SwordResult reroll(String userId, long instanceId) {
        long seed = random.nextLong();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance sword = save.require(instanceId);
            List<Map<String, Object>> lines = copy(sword.options());
            if (lines.stream().allMatch(OptionCatalogService::lockedOf)) {
                throw new IllegalArgumentException("every option line is locked");
            }
            Map<String, Integer> items = spendItem(save.specialItems(), REROLL_SCROLL);
            SeededRandom rng = new SeededRandom(seed);
            String lineage = WeaponIds.lineageOf(sword.weaponId());
            for (int i = 0; i < lines.size(); i++) {
                if (OptionCatalogService.lockedOf(lines.get(i))) {
                    continue;
                }
                // a new option, not repeating the other lines (locked or already rerolled)
                Set<String> taken = OptionCatalogService.idsOf(withoutIndex(lines, i));
                Map<String, Object> fresh = optionCatalogService.newLine(lineage, taken, rng::nextDouble,
                        OptionCatalogService.levelOf(lines.get(i)));
                lines.set(i, fresh);
            }
            return weaponStorageService.replace(save.withSpecialItems(items), sword.withOptions(lines));
        });
        economyLogService.logSpecialItemDeltas(userId, "option_reroll", String.valueOf(instanceId),
                Map.of(REROLL_SCROLL, -1), updated.specialItems(), Map.of("instanceId", instanceId));
        return new SwordResult(userId, updated.require(instanceId));
    }

    @Transactional
    public SwordResult lock(String userId, long instanceId, int line, boolean locked) {
        PlayerSaveData before = playerSaveService.getOrCreate(userId);
        boolean spends = locked && !OptionCatalogService.lockedOf(lineAt(copy(before.require(instanceId).options()), line));
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance sword = save.require(instanceId);
            List<Map<String, Object>> lines = copy(sword.options());
            Map<String, Object> target = lineAt(lines, line);
            if (OptionCatalogService.lockedOf(target) == locked) {
                throw new IllegalArgumentException(locked ? "option line is already locked" : "option line is not locked");
            }
            Map<String, Integer> items = save.specialItems();
            if (locked) {
                long lockedCount = lines.stream().filter(OptionCatalogService::lockedOf).count();
                if (lockedCount + 1 >= lines.size()) {
                    throw new IllegalArgumentException("at least one option line must stay unlocked");
                }
                items = spendItem(items, LOCK_SEAL);
            }
            target.put(OptionCatalogService.LOCKED, locked);
            return weaponStorageService.replace(save.withSpecialItems(items), sword.withOptions(lines));
        });
        if (spends) {
            economyLogService.logSpecialItemDeltas(userId, "option_lock", String.valueOf(instanceId),
                    Map.of(LOCK_SEAL, -1), updated.specialItems(), Map.of("instanceId", instanceId, "line", line));
        }
        return new SwordResult(userId, updated.require(instanceId));
    }

    @Transactional
    public SwordResult awaken(String userId, long instanceId) {
        long seed = random.nextLong();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance sword = save.require(instanceId);
            List<Map<String, Object>> lines = copy(sword.options());
            if (lines.size() >= optionCatalogService.maxLines(gradeOf(sword.weaponId()), sword.form())) {
                throw new IllegalArgumentException("this sword already has the most option lines for its grade");
            }
            Map<String, Integer> items = spendItem(save.specialItems(), AWAKENING_SCROLL);
            SeededRandom rng = new SeededRandom(seed);
            lines.add(optionCatalogService.newLine(WeaponIds.lineageOf(sword.weaponId()),
                    OptionCatalogService.idsOf(lines), rng::nextDouble, 0));
            return weaponStorageService.replace(save.withSpecialItems(items), sword.withOptions(lines));
        });
        economyLogService.logSpecialItemDeltas(userId, "option_awaken", String.valueOf(instanceId),
                Map.of(AWAKENING_SCROLL, -1), updated.specialItems(), Map.of("instanceId", instanceId));
        return new SwordResult(userId, updated.require(instanceId));
    }

    private static Map<String, Object> lineAt(List<Map<String, Object>> lines, int line) {
        if (line < 0 || line >= lines.size()) {
            throw new IllegalArgumentException("unknown option line: " + line);
        }
        return lines.get(line);
    }

    private static List<Map<String, Object>> copy(List<Map<String, Object>> lines) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> line : lines) {
            result.add(new LinkedHashMap<>(line));
        }
        return result;
    }

    private static List<Map<String, Object>> withoutIndex(List<Map<String, Object>> lines, int index) {
        List<Map<String, Object>> result = new ArrayList<>(lines);
        result.remove(index);
        return result;
    }

    private static Map<String, Integer> spendItem(Map<String, Integer> items, String itemId) {
        int owned = items.getOrDefault(itemId, 0);
        if (owned <= 0) {
            throw new IllegalArgumentException("not enough special items: " + itemId);
        }
        Map<String, Integer> next = new LinkedHashMap<>(items);
        if (owned == 1) {
            next.remove(itemId);
        } else {
            next.put(itemId, owned - 1);
        }
        return Map.copyOf(next);
    }

    private static Map<String, Object> details(String optionId, int line, int before, int after) {
        return Map.of("optionId", optionId, "line", line, "levelBefore", before, "levelAfter", after);
    }

    private static Grade gradeOf(String weaponId) {
        return Grade.from(WeaponIds.slotOf(weaponId).split("_")[0]);
    }

    private static final class Holder<T> {
        T value;
    }

    public record RefineQuote(int levelBefore, int levelAfter, double successRate, String scrollId,
                              String materialId, int materialAmount, boolean dropsOnFail) {
    }

    public record RefineResult(String userId, long instanceId, int line, String optionId, boolean success,
                               int levelBefore, int levelAfter, double successRate, double roll, WeaponInstance sword) {
        RefineResult withSword(WeaponInstance value) {
            return new RefineResult(userId, instanceId, line, optionId, success, levelBefore, levelAfter,
                    successRate, roll, value);
        }
    }

    public record SwordResult(String userId, WeaponInstance sword) {
    }
}
