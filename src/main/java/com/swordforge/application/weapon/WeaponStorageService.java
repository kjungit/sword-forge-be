package com.swordforge.application.weapon;

import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Rules for owned sword instances. Every save write goes through {@link #normalize(PlayerSaveData)}:
 * <ul>
 *   <li>each unlocked lineage has exactly one starter ({@code {lineage}_normal_01}),</li>
 *   <li>the equipped instance exists,</li>
 *   <li>stored ids carry a lineage,</li>
 *   <li>every sword has at least its grade's starting option lines, with values for its current grade.</li>
 * </ul>
 */
@Service
public class WeaponStorageService {

    // Capacity is per player (StorageCapacityService). A full storage blocks exchange purchases; enhancement
    // never adds a sword (except a fresh starter when the starter itself is enhanced).

    private final WeaponCatalogService weaponCatalogService;
    private final com.swordforge.application.option.OptionCatalogService optionCatalogService;

    private final com.swordforge.application.form.FormService formService;

    public WeaponStorageService(WeaponCatalogService weaponCatalogService,
                                com.swordforge.application.option.OptionCatalogService optionCatalogService,
                                com.swordforge.application.form.FormService formService) {
        this.formService = formService;
        this.weaponCatalogService = weaponCatalogService;
        this.optionCatalogService = optionCatalogService;
    }

    public PlayerSaveData normalize(PlayerSaveData save) {
        List<String> lineages = new ArrayList<>();
        for (String lineage : save.unlockedLineages()) {
            if (WeaponIds.isLineage(lineage) && !lineages.contains(lineage)) {
                lineages.add(lineage);
            }
        }
        if (!lineages.contains(WeaponIds.DEFAULT_LINEAGE)) {
            lineages.add(0, WeaponIds.DEFAULT_LINEAGE);
        }

        long nextId = save.nextInstanceId();
        Set<Long> seen = new HashSet<>();
        List<WeaponInstance> weapons = new ArrayList<>();
        for (WeaponInstance weapon : save.weapons()) {
            if (!seen.add(weapon.instanceId())) {
                throw new IllegalArgumentException("duplicate weapon instance id: " + weapon.instanceId());
            }
            WeaponDefinition definition = weaponCatalogService.findById(weapon.weaponId());
            weapons.add(weapon.withWeaponId(definition.id()));
            nextId = Math.max(nextId, weapon.instanceId() + 1);
        }

        // Exactly one starter per unlocked lineage.
        for (String lineage : lineages) {
            String starterId = WeaponIds.starterOf(lineage);
            boolean hasStarter = false;
            for (int i = 0; i < weapons.size(); i++) {
                WeaponInstance weapon = weapons.get(i);
                if (!weapon.starter() || !WeaponIds.lineageOf(weapon.weaponId()).equals(lineage)) {
                    continue;
                }
                if (hasStarter || !weapon.weaponId().equals(starterId)) {
                    weapons.set(i, weapon.withStarter(false));
                } else {
                    hasStarter = true;
                }
            }
            if (!hasStarter) {
                Optional<Integer> existing = indexOfFirst(weapons, starterId);
                if (existing.isPresent()) {
                    int index = existing.get();
                    weapons.set(index, weapons.get(index).withStarter(true).withLocked(false));
                } else {
                    weapons.add(new WeaponInstance(nextId++, starterId, WeaponInstance.FORM_BASE, List.of(),
                            false, true, Instant.now(), "starter"));
                }
            }
        }
        // Starters of locked-out lineages lose the flag.
        for (int i = 0; i < weapons.size(); i++) {
            WeaponInstance weapon = weapons.get(i);
            if (weapon.starter() && !lineages.contains(WeaponIds.lineageOf(weapon.weaponId()))) {
                weapons.set(i, weapon.withStarter(false));
            }
        }
        // Options (plan/03): fill up to the grade's starting lines (acquire, evolution, migration) and refresh
        // each line's value for the sword's current grade.
        for (int i = 0; i < weapons.size(); i++) {
            WeaponInstance weapon = weapons.get(i);
            // a form the grade cannot have (old data) reads as base
            if (!formService.allowed(com.swordforge.application.form.FormService.gradeOf(weapon.weaponId()), weapon.form())) {
                weapon = weapon.withForm(WeaponInstance.FORM_BASE);
            }
            var lines = optionCatalogService.fill(save.userId(), weapon.instanceId(), weapon.weaponId(), weapon.form(), weapon.options());
            weapons.set(i, weapon.withOptions(optionCatalogService.value(weapon.weaponId(), weapon.form(), lines)));
        }

        long equipped = save.equippedInstanceId();
        final long equippedId = equipped;
        if (weapons.stream().noneMatch(weapon -> weapon.instanceId() == equippedId)) {
            equipped = bestInLineage(weapons, WeaponIds.DEFAULT_LINEAGE)
                    .map(WeaponInstance::instanceId)
                    .orElseThrow();
        }

        String highest = save.highestReachedWeaponId() == null || save.highestReachedWeaponId().isBlank()
                ? WeaponIds.starterOf(WeaponIds.DEFAULT_LINEAGE)
                : WeaponIds.normalize(save.highestReachedWeaponId());
        PlayerSaveData normalized = new PlayerSaveData(
                save.userId(),
                equipped,
                weapons,
                nextId,
                lineages,
                save.materials(),
                save.specialItems(),
                normalizeIds(save.unlockedWeaponShop()),
                normalizeIds(save.discoveredWeaponIds()),
                highest,
                save.pityStacks(),
                save.updatedAt() == null ? Instant.now() : save.updatedAt(),
                save.storage()
        );
        // Starters and anything equipped count as discovered and exchangeable.
        List<String> discovered = new ArrayList<>(normalized.discoveredWeaponIds());
        List<String> shop = new ArrayList<>(normalized.unlockedWeaponShop());
        for (WeaponInstance weapon : weapons) {
            if (weapon.starter() || weapon.instanceId() == equipped) {
                addUnique(discovered, weapon.weaponId());
                addUnique(shop, weapon.weaponId());
            }
        }
        return new PlayerSaveData(normalized.userId(), normalized.equippedInstanceId(), normalized.weapons(),
                normalized.nextInstanceId(), normalized.unlockedLineages(), normalized.materials(),
                normalized.specialItems(), shop, discovered, normalized.highestReachedWeaponId(),
                normalized.pityStacks(), normalized.updatedAt(), normalized.storage());
    }

    /** Adds a new base-form instance and returns the save plus the new instance. */
    public Added add(PlayerSaveData save, String weaponId, String source) {
        WeaponDefinition definition = weaponCatalogService.findById(weaponId);
        WeaponInstance instance = WeaponInstance.create(save.nextInstanceId(), definition.id(), source);
        List<WeaponInstance> weapons = new ArrayList<>(save.weapons());
        weapons.add(instance);
        return new Added(save.withWeapons(weapons, save.equippedInstanceId()), instance);
    }

    public PlayerSaveData replace(PlayerSaveData save, WeaponInstance updated) {
        List<WeaponInstance> weapons = new ArrayList<>(save.weapons());
        for (int i = 0; i < weapons.size(); i++) {
            if (weapons.get(i).instanceId() == updated.instanceId()) {
                weapons.set(i, updated);
                return save.withWeapons(weapons, save.equippedInstanceId());
            }
        }
        throw new IllegalArgumentException("unknown weapon instance: " + updated.instanceId());
    }

    public PlayerSaveData remove(PlayerSaveData save, Collection<Long> instanceIds) {
        Set<Long> ids = Set.copyOf(instanceIds);
        List<WeaponInstance> weapons = save.weapons().stream()
                .filter(weapon -> !ids.contains(weapon.instanceId()))
                .toList();
        if (weapons.size() != save.weapons().size() - ids.size()) {
            throw new IllegalArgumentException("unknown weapon instance in " + instanceIds);
        }
        return save.withWeapons(weapons, save.equippedInstanceId());
    }

    public boolean isFull(PlayerSaveData save) {
        return save.weapons().size() >= StorageCapacityService.capacityOf(save.storage());
    }

    /**
     * Checks that instances can be consumed (sold, dismantled, used as material): they exist, are distinct
     * and are not equipped, locked or a starter.
     */
    public List<WeaponInstance> requireSpare(PlayerSaveData save, Collection<Long> instanceIds, String purpose) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return List.of();
        }
        Set<Long> seen = new HashSet<>();
        List<WeaponInstance> result = new ArrayList<>();
        for (Long id : instanceIds) {
            if (id == null || !seen.add(id)) {
                throw new IllegalArgumentException("duplicate weapon instance for " + purpose + ": " + id);
            }
            WeaponInstance weapon = save.require(id);
            if (weapon.instanceId() == save.equippedInstanceId()) {
                throw new IllegalArgumentException("equipped weapon cannot be used for " + purpose);
            }
            if (weapon.locked()) {
                throw new IllegalArgumentException("locked weapon cannot be used for " + purpose + ": " + id);
            }
            if (weapon.starter()) {
                throw new IllegalArgumentException("starter weapon cannot be used for " + purpose);
            }
            result.add(weapon);
        }
        return List.copyOf(result);
    }

    /** Spare instances of one weapon id, oldest first (legacy count-based requests). */
    public List<Long> pickSpare(PlayerSaveData save, String weaponId, int amount, String purpose) {
        String id = weaponCatalogService.findById(weaponId).id();
        List<Long> picked = save.weapons().stream()
                .filter(weapon -> weapon.weaponId().equals(id))
                .filter(weapon -> isSpare(save, weapon))
                .sorted(Comparator.comparingLong(WeaponInstance::instanceId))
                .limit(amount)
                .map(WeaponInstance::instanceId)
                .toList();
        if (picked.size() < amount) {
            boolean locked = save.weapons().stream().anyMatch(weapon -> weapon.weaponId().equals(id) && weapon.locked());
            if (locked) {
                throw new IllegalArgumentException("weapon is locked: " + weaponId);
            }
            if (WeaponIds.STARTER_SLOT.equals(WeaponIds.slotOf(id)) && purpose.equals("sale")) {
                throw new IllegalArgumentException("cannot sell the only starter weapon");
            }
            throw new IllegalArgumentException("not enough spare weapon copies for " + purpose + ": " + weaponId);
        }
        return picked;
    }

    public int pickSpareCount(PlayerSaveData save, String weaponId) {
        String id = weaponCatalogService.findById(weaponId).id();
        return (int) save.weapons().stream().filter(weapon -> weapon.weaponId().equals(id) && isSpare(save, weapon)).count();
    }

    public boolean isSpare(PlayerSaveData save, WeaponInstance weapon) {
        return weapon.instanceId() != save.equippedInstanceId() && !weapon.locked() && !weapon.starter();
    }

    /** Highest grade/stage instance of a lineage, or its starter. */
    public Optional<WeaponInstance> bestInLineage(List<WeaponInstance> weapons, String lineage) {
        return weapons.stream()
                .filter(weapon -> WeaponIds.lineageOf(weapon.weaponId()).equals(lineage))
                .max(Comparator
                        .comparing((WeaponInstance weapon) -> weaponCatalogService.findById(weapon.weaponId()), WeaponCatalogService.BY_GRADE_THEN_STAGE)
                        .thenComparing(WeaponInstance::instanceId, Comparator.reverseOrder()));
    }

    public boolean hasGrade(List<WeaponInstance> weapons, String lineage, Grade grade) {
        return weapons.stream()
                .map(weapon -> weaponCatalogService.findById(weapon.weaponId()))
                .anyMatch(definition -> definition.lineage().equals(lineage) && definition.grade() == grade);
    }

    private Optional<Integer> indexOfFirst(List<WeaponInstance> weapons, String weaponId) {
        for (int i = 0; i < weapons.size(); i++) {
            if (weapons.get(i).weaponId().equals(weaponId)) {
                return Optional.of(i);
            }
        }
        return Optional.empty();
    }

    private List<String> normalizeIds(List<String> ids) {
        LinkedHashMap<String, Boolean> unique = new LinkedHashMap<>();
        for (String id : ids) {
            if (weaponCatalogService.exists(id)) {
                unique.put(weaponCatalogService.findById(id).id(), true);
            }
        }
        return List.copyOf(unique.keySet());
    }

    private static void addUnique(List<String> list, String value) {
        if (!list.contains(value)) {
            list.add(value);
        }
    }

    public record Added(PlayerSaveData save, WeaponInstance instance) {
    }
}
