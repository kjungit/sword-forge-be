package com.swordforge.application.option;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.option.SwordEssenceEntity;
import com.swordforge.domain.option.SwordEssenceRepository;
import com.swordforge.domain.option.SwordOptionCatalog;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 검혼 정수 (plan/03): when stage enhancing destroys a sword, one of its option lines is kept at
 * {@code essence.dropChance}; with 혼백 보존부 every line is kept (the charm is spent only on a destruction).
 * 검혼 이식서 grafts an essence onto another sword: a new line while there is room, otherwise it replaces a
 * chosen line. Kind, roll and level move; the value follows the target sword's grade.
 * The essence count is mirrored in specialItems["sword_soul_essence"] for the item lists.
 */
@Service
public class EssenceService {

    private final SwordEssenceRepository repository;
    private final PlayerSaveService playerSaveService;
    private final WeaponStorageService weaponStorageService;
    private final OptionCatalogService optionCatalogService;
    private final EconomyLogService economyLogService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.forge.FacilityService facilityService;

    public EssenceService(SwordEssenceRepository repository, PlayerSaveService playerSaveService,
                          WeaponStorageService weaponStorageService, OptionCatalogService optionCatalogService,
                          EconomyLogService economyLogService, Clock clock) {
        this.repository = repository;
        this.playerSaveService = playerSaveService;
        this.weaponStorageService = weaponStorageService;
        this.optionCatalogService = optionCatalogService;
        this.economyLogService = economyLogService;
        this.clock = clock;
    }

    private SwordOptionCatalog.Essence rules() {
        return optionCatalogService.catalog().essence();
    }

    public String soulKeeperItemId() {
        return rules().soulKeeperItemId();
    }

    /**
     * A sword was destroyed. {@code roll} decides the one-line drop, {@code pick} (0..1) which line.
     * Returns the essences made (empty when nothing was kept).
     */
    @Transactional
    public List<EssenceView> onDestroyed(String userId, WeaponInstance destroyed, boolean useSoulKeeper, double roll, double pick) {
        List<Map<String, Object>> lines = destroyed.options();
        if (lines.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> kept;
        if (useSoulKeeper) {
            kept = lines;
        } else if (roll < rules().dropChance() + facilityService.essenceBonus(userId)) {
            kept = List.of(lines.get(Math.min(lines.size() - 1, (int) Math.floor(pick * lines.size()))));
        } else {
            return List.of();
        }
        String grade = gradeOf(destroyed.weaponId()).code();
        List<EssenceView> made = new ArrayList<>();
        for (Map<String, Object> line : kept) {
            SwordEssenceEntity entity = repository.save(new SwordEssenceEntity(userId, OptionCatalogService.idOf(line),
                    OptionCatalogService.rollOf(line), OptionCatalogService.levelOf(line), grade, destroyed.weaponId(),
                    clock.instant()));
            made.add(view(entity));
        }
        String essenceItem = rules().essenceItemId();
        String keeper = rules().soulKeeperItemId();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            Map<String, Integer> items = new LinkedHashMap<>(save.specialItems());
            items.merge(essenceItem, made.size(), Integer::sum);
            if (useSoulKeeper) {
                int owned = items.getOrDefault(keeper, 0);
                if (owned <= 0) {
                    throw new IllegalArgumentException("not enough special items: " + keeper);
                }
                if (owned == 1) items.remove(keeper); else items.put(keeper, owned - 1);
            }
            return save.withSpecialItems(Map.copyOf(items));
        });
        Map<String, Integer> deltas = new LinkedHashMap<>();
        deltas.put(essenceItem, made.size());
        if (useSoulKeeper) {
            deltas.put(keeper, -1);
        }
        economyLogService.logSpecialItemDeltas(userId, "essence_drop", destroyed.weaponId(), deltas,
                updated.specialItems(), Map.of("instanceId", destroyed.instanceId(), "soulKeeper", useSoulKeeper));
        return made;
    }

    public List<EssenceView> list(String userId) {
        return repository.findByUserIdOrderByCreatedAt(userId).stream().map(this::view).toList();
    }

    /** Grafts an essence; {@code line} is required only when the sword has no free line (it is replaced). */
    @Transactional
    public OptionService.SwordResult graft(String userId, String essenceId, long instanceId, Integer line) {
        SwordEssenceEntity essence = repository.findById(essenceId)
                .filter(e -> e.getUserId().equals(userId))
                .orElseThrow(() -> new IllegalArgumentException("unknown essence: " + essenceId));
        String scroll = rules().graftItemId();
        String essenceItem = rules().essenceItemId();
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            WeaponInstance sword = save.require(instanceId);
            List<Map<String, Object>> lines = new ArrayList<>();
            for (Map<String, Object> l : sword.options()) {
                lines.add(new LinkedHashMap<>(l));
            }
            int max = optionCatalogService.maxLines(gradeOf(sword.weaponId()), sword.form());
            Integer replace = null;
            if (lines.size() >= max) {
                if (line == null || line < 0 || line >= lines.size()) {
                    throw new IllegalArgumentException("choose an option line to replace");
                }
                replace = line;
            }
            List<Map<String, Object>> others = new ArrayList<>(lines);
            if (replace != null) {
                others.remove((int) replace);
            }
            Set<String> taken = OptionCatalogService.idsOf(others);
            if (taken.contains(essence.getOptionId())) {
                throw new IllegalArgumentException("this sword already has the option: " + essence.getOptionId());
            }
            Map<String, Object> grafted = new LinkedHashMap<>();
            grafted.put(OptionCatalogService.ID, essence.getOptionId());
            grafted.put(OptionCatalogService.ROLL, essence.getRoll());
            grafted.put(OptionCatalogService.LEVEL, essence.getLevel());
            grafted.put(OptionCatalogService.LOCKED, false);
            if (replace != null) {
                lines.set(replace, grafted);
            } else {
                lines.add(grafted);
            }
            Map<String, Integer> items = new LinkedHashMap<>(save.specialItems());
            spend(items, scroll);
            if (items.getOrDefault(essenceItem, 0) > 0) {
                spend(items, essenceItem);
            }
            return weaponStorageService.replace(save.withSpecialItems(Map.copyOf(items)), sword.withOptions(lines));
        });
        repository.delete(essence);
        economyLogService.logSpecialItemDeltas(userId, "essence_graft", essenceId, Map.of(scroll, -1, essenceItem, -1),
                updated.specialItems(), Map.of("instanceId", instanceId, "optionId", essence.getOptionId()));
        return new OptionService.SwordResult(userId, updated.require(instanceId));
    }

    private static void spend(Map<String, Integer> items, String itemId) {
        int owned = items.getOrDefault(itemId, 0);
        if (owned <= 0) {
            throw new IllegalArgumentException("not enough special items: " + itemId);
        }
        if (owned == 1) items.remove(itemId); else items.put(itemId, owned - 1);
    }

    private EssenceView view(SwordEssenceEntity e) {
        SwordOptionCatalog.Definition definition = optionCatalogService.find(e.getOptionId());
        Map<String, Object> line = Map.of(OptionCatalogService.ID, e.getOptionId(), OptionCatalogService.ROLL, e.getRoll(),
                OptionCatalogService.LEVEL, e.getLevel());
        return new EssenceView(e.getEssenceId(), e.getOptionId(), definition.nameKo(), definition.effect(), definition.unit(),
                e.getLevel(), e.getGrade(), optionCatalogService.valueOf(line, Grade.from(e.getGrade())),
                e.getSourceWeaponId(), e.getCreatedAt().toString());
    }

    private static Grade gradeOf(String weaponId) {
        return Grade.from(WeaponIds.slotOf(weaponId).split("_")[0]);
    }

    /** value: on a sword of the essence's own grade; grafting recalculates it for the target. */
    public record EssenceView(String essenceId, String optionId, String nameKo, String effect, String unit, int level,
                              String grade, double value, String sourceWeaponId, String createdAt) {
    }
}
