package com.swordforge.application.lineage;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.LineageDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sword lineages (plan/02, plan/03 계열 해금): 흑옥 is open from the start; 적염 and 청뢰 open with their seed
 * (적염의 불씨 from 화묵's first defeat, 청뢰의 불씨 from 죽검's). Unlocking consumes the seed and adds the lineage;
 * saving then gives the lineage's starter sword (WeaponStorageService.normalize keeps one starter per lineage).
 */
@Service
public class LineageService {

    /** Display order: 흑옥 → 적염 → 청뢰 (the gate cycle in lineages.json). */
    private static final List<String> ORDER = List.of("jade", "ember", "thunder");

    private final WeaponCatalogService weaponCatalogService;
    private final PlayerSaveService playerSaveService;
    private final EconomyLogService economyLogService;

    public LineageService(
            WeaponCatalogService weaponCatalogService,
            PlayerSaveService playerSaveService,
            EconomyLogService economyLogService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.playerSaveService = playerSaveService;
        this.economyLogService = economyLogService;
    }

    /** Every lineage with whether this player has it open and how many unlock seeds they hold. */
    public List<LineageStatus> status(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        List<LineageStatus> out = new ArrayList<>();
        List<LineageDefinition> ordered = new ArrayList<>(weaponCatalogService.findLineages());
        ordered.sort(java.util.Comparator.comparingInt(l -> ORDER.indexOf(l.id())));
        for (LineageDefinition lineage : ordered) {
            String item = lineage.unlockItemId();
            out.add(new LineageStatus(
                    lineage.id(), lineage.nameKo(), lineage.nameEn(), item, lineage.gateLineage(),
                    save.unlockedLineages().contains(lineage.id()),
                    item == null ? 0 : save.specialItems().getOrDefault(item, 0)
            ));
        }
        return List.copyOf(out);
    }

    @Transactional
    public UnlockResult unlock(String userId, String lineageId) {
        LineageDefinition lineage = weaponCatalogService.findLineage(lineageId);
        String item = lineage.unlockItemId();
        if (item == null) {
            throw new IllegalArgumentException("lineage is open from the start: " + lineageId);
        }
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            if (save.unlockedLineages().contains(lineage.id())) {
                throw new IllegalArgumentException("lineage already unlocked: " + lineageId);
            }
            int owned = save.specialItems().getOrDefault(item, 0);
            if (owned <= 0) {
                throw new IllegalArgumentException("not enough special items: " + item);
            }
            Map<String, Integer> items = new LinkedHashMap<>(save.specialItems());
            if (owned == 1) {
                items.remove(item);
            } else {
                items.put(item, owned - 1);
            }
            List<String> lineages = new ArrayList<>(save.unlockedLineages());
            lineages.add(lineage.id());
            return save.withSpecialItems(Map.copyOf(items)).withUnlockedLineages(List.copyOf(lineages));
        });
        economyLogService.logSpecialItemDeltas(userId, "lineage_unlock", lineage.id(), Map.of(item, -1),
                updated.specialItems(), Map.of("lineage", lineage.id()));
        var starter = updated.weapons().stream()
                .filter(w -> w.starter() && w.weaponId().startsWith(lineage.id() + "_"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing starter for " + lineage.id()));
        return new UnlockResult(userId, lineage.id(), starter.instanceId(), starter.weaponId(), updated.unlockedLineages());
    }

    public record LineageStatus(String id, String nameKo, String nameEn, String unlockItemId, String gateLineage,
                                boolean unlocked, int seeds) {
    }

    public record UnlockResult(String userId, String lineage, long starterInstanceId, String starterWeaponId,
                               List<String> unlockedLineages) {
    }
}
