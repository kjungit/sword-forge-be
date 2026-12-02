package com.swordforge.domain.save;

import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * A player's save. Swords are instances ({@link WeaponInstance}); counts, owned ids and the current
 * weapon id are derived from them. PlayerSaveService keeps the invariants (starter per lineage,
 * equipped instance exists) whenever a save is written.
 */
public record PlayerSaveData(
        String userId,
        long equippedInstanceId,
        List<WeaponInstance> weapons,
        long nextInstanceId,
        List<String> unlockedLineages,
        // Owned materials including gold. Long because gold reaches the trillions (plan/08 골드 성장).
        Map<String, Long> materials,
        Map<String, Integer> specialItems,
        List<String> unlockedWeaponShop,
        List<String> discoveredWeaponIds,
        String highestReachedWeaponId,
        Map<String, Integer> pityStacks,
        Instant updatedAt,
        StorageState storage
) {

    public PlayerSaveData {
        storage = storage == null ? StorageState.EMPTY : storage;
        weapons = weapons == null ? List.of() : List.copyOf(weapons);
        unlockedLineages = unlockedLineages == null || unlockedLineages.isEmpty()
                ? List.of(WeaponIds.DEFAULT_LINEAGE)
                : List.copyOf(unlockedLineages);
        materials = materials == null ? Map.of() : Map.copyOf(materials);
        specialItems = specialItems == null ? Map.of() : Map.copyOf(specialItems);
        unlockedWeaponShop = unlockedWeaponShop == null ? List.of() : List.copyOf(unlockedWeaponShop);
        discoveredWeaponIds = discoveredWeaponIds == null ? List.of() : List.copyOf(discoveredWeaponIds);
        pityStacks = pityStacks == null ? Map.of() : Map.copyOf(pityStacks);
    }

    /**
     * Legacy shape (weapon id -> count). Used by the admin save API and tests; the counts are expanded
     * into base-form instances. Ids without a lineage are read as jade.
     */
    public PlayerSaveData(
            String userId,
            String currentWeaponId,
            Map<String, ? extends Number> materials,
            Map<String, Integer> specialItems,
            Map<String, Integer> weaponInventory,
            List<String> lockedWeaponIds,
            List<String> ownedWeaponIds,
            List<String> unlockedWeaponShop,
            List<String> discoveredWeaponIds,
            String highestReachedWeaponId,
            Map<String, Integer> pityStacks,
            Instant updatedAt
    ) {
        this(LegacyWeapons.expand(userId, currentWeaponId, weaponInventory, lockedWeaponIds, longs(materials), specialItems,
                unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, updatedAt));
    }

    /** Legacy shape without locked ids. */
    public PlayerSaveData(
            String userId,
            String currentWeaponId,
            Map<String, ? extends Number> materials,
            Map<String, Integer> specialItems,
            Map<String, Integer> weaponInventory,
            List<String> ownedWeaponIds,
            List<String> unlockedWeaponShop,
            List<String> discoveredWeaponIds,
            String highestReachedWeaponId,
            Map<String, Integer> pityStacks,
            Instant updatedAt
    ) {
        this(userId, currentWeaponId, materials, specialItems, weaponInventory, List.of(), ownedWeaponIds,
                unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, updatedAt);
    }

    private PlayerSaveData(PlayerSaveData other) {
        this(other.userId, other.equippedInstanceId, other.weapons, other.nextInstanceId, other.unlockedLineages,
                other.materials, other.specialItems, other.unlockedWeaponShop, other.discoveredWeaponIds,
                other.highestReachedWeaponId, other.pityStacks, other.updatedAt, other.storage);
    }

    // ---- derived views ----

    public Optional<WeaponInstance> find(long instanceId) {
        return weapons.stream().filter(weapon -> weapon.instanceId() == instanceId).findFirst();
    }

    public WeaponInstance require(long instanceId) {
        return find(instanceId).orElseThrow(() -> new IllegalArgumentException("unknown weapon instance: " + instanceId));
    }

    public Optional<WeaponInstance> equipped() {
        return find(equippedInstanceId);
    }

    /** Weapon id of the equipped sword (null only before the save is normalized). */
    public String currentWeaponId() {
        return equipped().map(WeaponInstance::weaponId).orElse(null);
    }

    /** Weapon id -> number of owned instances. */
    public Map<String, Integer> weaponInventory() {
        Map<String, Integer> counts = new TreeMap<>();
        for (WeaponInstance weapon : weapons) {
            counts.merge(weapon.weaponId(), 1, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    public List<String> ownedWeaponIds() {
        return weapons.stream().map(WeaponInstance::weaponId).distinct().sorted().toList();
    }

    public List<String> lockedWeaponIds() {
        return weapons.stream().filter(WeaponInstance::locked).map(WeaponInstance::weaponId).distinct().sorted().toList();
    }

    // ---- copies ----

    /** Copies any number map (e.g. a cost table in ints) into material amounts. */
    public static Map<String, Long> longs(Map<String, ? extends Number> values) {
        if (values == null) {
            return Map.of();
        }
        Map<String, Long> out = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (value != null) {
                out.put(key, value.longValue());
            }
        });
        return Map.copyOf(out);
    }

    public PlayerSaveData withMaterials(Map<String, Long> value) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, unlockedLineages, value,
                specialItems, unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, Instant.now(), storage);
    }

    public PlayerSaveData withSpecialItems(Map<String, Integer> value) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, unlockedLineages, materials,
                value, unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, Instant.now(), storage);
    }

    public PlayerSaveData withPityStacks(Map<String, Integer> value) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, unlockedLineages, materials,
                specialItems, unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, value, Instant.now(), storage);
    }

    public PlayerSaveData withWeapons(List<WeaponInstance> value, long equipped) {
        long next = nextInstanceId;
        for (WeaponInstance weapon : value) {
            next = Math.max(next, weapon.instanceId() + 1);
        }
        return new PlayerSaveData(userId, equipped, value, next, unlockedLineages, materials, specialItems,
                unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, Instant.now(), storage);
    }

    public PlayerSaveData withEquipped(long instanceId) {
        return withWeapons(weapons, instanceId);
    }

    public PlayerSaveData withProgress(List<String> shop, List<String> discovered, String highest) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, unlockedLineages, materials,
                specialItems, shop, discovered, highest, pityStacks, Instant.now(), storage);
    }

    public PlayerSaveData withStorage(StorageState value) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, unlockedLineages, materials,
                specialItems, unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, Instant.now(), value);
    }

    public PlayerSaveData withUnlockedLineages(List<String> value) {
        return new PlayerSaveData(userId, equippedInstanceId, weapons, nextInstanceId, value, materials,
                specialItems, unlockedWeaponShop, discoveredWeaponIds, highestReachedWeaponId, pityStacks, Instant.now(), storage);
    }

    /** Converts the legacy count-based shape into instances. Pure: no catalog lookups. */
    static final class LegacyWeapons {

        private LegacyWeapons() {
        }

        static PlayerSaveData expand(
                String userId,
                String currentWeaponId,
                Map<String, Integer> weaponInventory,
                List<String> lockedWeaponIds,
                Map<String, Long> materials,
                Map<String, Integer> specialItems,
                List<String> unlockedWeaponShop,
                List<String> discoveredWeaponIds,
                String highestReachedWeaponId,
                Map<String, Integer> pityStacks,
                Instant updatedAt
        ) {
            Map<String, Integer> counts = new TreeMap<>();
            if (weaponInventory != null) {
                weaponInventory.forEach((id, count) -> {
                    if (count != null && count > 0) {
                        counts.merge(WeaponIds.normalize(id), count, Integer::sum);
                    }
                });
            }
            Set<String> locked = lockedWeaponIds == null ? Set.of()
                    : Set.copyOf(lockedWeaponIds.stream().map(WeaponIds::normalize).toList());
            String current = WeaponIds.normalize(currentWeaponId);
            List<WeaponInstance> weapons = new ArrayList<>();
            long nextId = 1;
            long equipped = 0;
            Set<String> starterAssigned = new java.util.HashSet<>();
            Instant now = updatedAt == null ? Instant.now() : updatedAt;
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                String weaponId = entry.getKey();
                boolean isStarterSlot = WeaponIds.STARTER_SLOT.equals(WeaponIds.slotOf(weaponId));
                for (int i = 0; i < entry.getValue(); i++) {
                    boolean starter = isStarterSlot && starterAssigned.add(WeaponIds.lineageOf(weaponId));
                    weapons.add(new WeaponInstance(nextId, weaponId, WeaponInstance.FORM_BASE, List.of(),
                            locked.contains(weaponId), starter, now, "migration"));
                    if (equipped == 0 && weaponId.equals(current)) {
                        equipped = nextId;
                    }
                    nextId++;
                }
            }
            weapons.sort(Comparator.comparingLong(WeaponInstance::instanceId));
            List<String> lineages = new ArrayList<>();
            lineages.add(WeaponIds.DEFAULT_LINEAGE);
            for (WeaponInstance weapon : weapons) {
                String lineage = WeaponIds.lineageOf(weapon.weaponId());
                if (!lineages.contains(lineage)) {
                    lineages.add(lineage);
                }
            }
            return new PlayerSaveData(
                    userId,
                    equipped,
                    weapons,
                    nextId,
                    lineages,
                    materials,
                    specialItems,
                    normalizeIds(unlockedWeaponShop),
                    normalizeIds(discoveredWeaponIds),
                    WeaponIds.normalize(highestReachedWeaponId),
                    pityStacks,
                    now,
                    StorageState.EMPTY
            );
        }

        private static List<String> normalizeIds(List<String> ids) {
            if (ids == null) {
                return List.of();
            }
            LinkedHashMap<String, Boolean> unique = new LinkedHashMap<>();
            for (String id : ids) {
                unique.put(WeaponIds.normalize(id), true);
            }
            return List.copyOf(unique.keySet());
        }
    }
}
