package com.swordforge.application.save;

import com.swordforge.domain.save.PlayerSaveEntity;
import com.swordforge.domain.save.PlayerSaveRepository;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.save.StorageState;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Service
public class PlayerSaveService {

    public static final String GOLD_MATERIAL_ID = "gold";
    public static final long DEFAULT_STARTING_GOLD = 100_000L;

    private static final TypeReference<Map<String, Integer>> MAP_INTEGER_TYPE = new TypeReference<>() {};
    private static final TypeReference<Map<String, Long>> MAP_LONG_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<String>> LIST_STRING_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<WeaponInstance>> WEAPON_LIST_TYPE = new TypeReference<>() {};

    private final PlayerSaveRepository playerSaveRepository;
    private final ObjectMapper objectMapper;
    private final WeaponStorageService weaponStorageService;

    public PlayerSaveService(
            PlayerSaveRepository playerSaveRepository,
            ObjectMapper objectMapper,
            WeaponStorageService weaponStorageService
    ) {
        this.playerSaveRepository = playerSaveRepository;
        this.objectMapper = objectMapper;
        this.weaponStorageService = weaponStorageService;
    }

    public PlayerSaveData getOrCreate(String userId) {
        return playerSaveRepository.findById(userId)
                .map(this::toDomain)
                .orElseGet(() -> {
                    PlayerSaveData defaultSave = createDefaultSave(userId);
                    playerSaveRepository.save(toEntity(defaultSave));
                    return defaultSave;
                });
    }

    @Transactional
    public PlayerSaveData upsert(PlayerSaveData saveData) {
        PlayerSaveData normalized = weaponStorageService.normalize(saveData);
        normalized = new PlayerSaveData(
                normalized.userId(),
                normalized.equippedInstanceId(),
                normalized.weapons(),
                normalized.nextInstanceId(),
                normalized.unlockedLineages(),
                normalized.materials(),
                normalized.specialItems(),
                normalized.unlockedWeaponShop(),
                normalized.discoveredWeaponIds(),
                normalized.highestReachedWeaponId(),
                normalized.pityStacks(),
                Instant.now(),
                normalized.storage()
        );
        PlayerSaveEntity entity = playerSaveRepository.findById(normalized.userId()).orElse(null);
        if (entity == null) {
            entity = toEntity(normalized);
        } else {
            applyToEntity(entity, normalized);
        }
        playerSaveRepository.save(entity);
        return normalized;
    }

    @Transactional
    public PlayerSaveData mutate(String userId, Function<PlayerSaveData, PlayerSaveData> mutator) {
        PlayerSaveData current = getOrCreate(userId);
        PlayerSaveData mutated = mutator.apply(current);
        if (!userId.equals(mutated.userId())) {
            throw new IllegalArgumentException("save user id mismatch");
        }
        return upsert(mutated);
    }

    /** Adds amounts (any number type, e.g. an int reward table) to the owned materials. */
    public Map<String, Long> mergeMaterials(Map<String, Long> currentMaterials, Map<String, ? extends Number> addedMaterials) {
        Map<String, Long> merged = new LinkedHashMap<>(currentMaterials);
        for (Map.Entry<String, ? extends Number> entry : addedMaterials.entrySet()) {
            merged.merge(entry.getKey(), entry.getValue().longValue(), Long::sum);
        }
        return Map.copyOf(merged);
    }

    /** Owned amount of one material (0 when missing). */
    public static long amountOf(Map<String, Long> materials, String materialId) {
        Long value = materials.get(materialId);
        return value == null ? 0L : value;
    }

    /**
     * Takes a cost (any number type) from the owned materials; throws when one is short.
     * Materials that reach 0 are removed.
     */
    public static Map<String, Long> deductMaterials(Map<String, Long> owned, Map<String, ? extends Number> cost) {
        Map<String, Long> remaining = new LinkedHashMap<>(owned);
        for (Map.Entry<String, ? extends Number> entry : cost.entrySet()) {
            long need = entry.getValue().longValue();
            long have = amountOf(remaining, entry.getKey());
            if (have < need) {
                throw new IllegalArgumentException("not enough materials: " + entry.getKey());
            }
            remaining.put(entry.getKey(), have - need);
        }
        return dropEmpty(remaining);
    }

    /** Copy without entries at 0 or below. */
    public static Map<String, Long> dropEmpty(Map<String, Long> values) {
        Map<String, Long> result = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (value != null && value > 0) {
                result.put(key, value);
            }
        });
        return Map.copyOf(result);
    }

    public long goldOf(Map<String, Long> materials) {
        return amountOf(materials, GOLD_MATERIAL_ID);
    }

    public Map<String, Long> addGold(Map<String, Long> materials, long amount) {
        if (amount <= 0) {
            return Map.copyOf(materials);
        }
        Map<String, Long> updated = new LinkedHashMap<>(materials);
        updated.merge(GOLD_MATERIAL_ID, amount, Math::addExact);
        return Map.copyOf(updated);
    }

    public Map<String, Long> spendGold(Map<String, Long> materials, long amount) {
        if (amount <= 0) {
            return Map.copyOf(materials);
        }
        long current = goldOf(materials);
        if (current < amount) {
            throw new IllegalArgumentException("not enough gold");
        }
        Map<String, Long> updated = new LinkedHashMap<>(materials);
        long next = current - amount;
        if (next <= 0) {
            updated.remove(GOLD_MATERIAL_ID);
        } else {
            updated.put(GOLD_MATERIAL_ID, next);
        }
        return Map.copyOf(updated);
    }

    public List<String> appendUnique(List<String> source, String value) {
        if (source.contains(value)) {
            return source;
        }
        List<String> updated = new java.util.ArrayList<>(source);
        updated.add(value);
        return List.copyOf(updated);
    }

    public List<String> removeValue(List<String> source, String value) {
        if (!source.contains(value)) {
            return source;
        }
        List<String> updated = new java.util.ArrayList<>(source);
        updated.removeIf(value::equals);
        return List.copyOf(updated);
    }

    public Map<String, Integer> incrementPityStack(Map<String, Integer> pityStacks, String key) {
        Map<String, Integer> updated = new LinkedHashMap<>(pityStacks);
        updated.merge(key, 1, Integer::sum);
        return Map.copyOf(updated);
    }

    public Map<String, Integer> resetPityStack(Map<String, Integer> pityStacks, String key) {
        if (!pityStacks.containsKey(key)) {
            return Map.copyOf(pityStacks);
        }
        Map<String, Integer> updated = new LinkedHashMap<>(pityStacks);
        updated.remove(key);
        return Map.copyOf(updated);
    }

    private PlayerSaveData createDefaultSave(String userId) {
        // normalize() adds the jade starter instance and equips it.
        return weaponStorageService.normalize(new PlayerSaveData(
                userId,
                0L,
                List.of(),
                1L,
                List.of(WeaponIds.DEFAULT_LINEAGE),
                Map.of(GOLD_MATERIAL_ID, DEFAULT_STARTING_GOLD),
                Map.of(),
                List.of(),
                List.of(),
                WeaponIds.starterOf(WeaponIds.DEFAULT_LINEAGE),
                Map.of(),
                Instant.now(),
                StorageState.EMPTY
        ));
    }

    private PlayerSaveData toDomain(PlayerSaveEntity entity) {
        if (entity.getWeaponsJson() == null || entity.getWeaponsJson().isBlank()) {
            // Saved before V9: expand the weapon id -> count inventory into instances.
            PlayerSaveData legacy = new PlayerSaveData(
                    entity.getUserId(),
                    entity.getCurrentWeaponId(),
                    readLongMap(entity.getMaterialsJson()),
                    readMap(entity.getSpecialItemsJson()),
                    readMap(entity.getWeaponInventoryJson()),
                    readList(entity.getLockedWeaponIdsJson()),
                    List.of(),
                    readList(entity.getUnlockedWeaponShopJson()),
                    readList(entity.getDiscoveredWeaponIdsJson()),
                    entity.getHighestReachedWeaponId(),
                    readMap(entity.getPityStacksJson()),
                    entity.getUpdatedAt()
            );
            return weaponStorageService.normalize(legacy.withStorage(readStorage(entity.getStorageJson())));
        }
        return new PlayerSaveData(
                entity.getUserId(),
                entity.getEquippedInstanceId(),
                readWeapons(entity.getWeaponsJson()),
                entity.getNextInstanceId(),
                readList(entity.getUnlockedLineagesJson()),
                readLongMap(entity.getMaterialsJson()),
                readMap(entity.getSpecialItemsJson()),
                readList(entity.getUnlockedWeaponShopJson()),
                readList(entity.getDiscoveredWeaponIdsJson()),
                entity.getHighestReachedWeaponId(),
                readMap(entity.getPityStacksJson()),
                entity.getUpdatedAt(),
                readStorage(entity.getStorageJson())
        );
    }

    private PlayerSaveEntity toEntity(PlayerSaveData data) {
        PlayerSaveEntity entity = new PlayerSaveEntity(
                data.userId(),
                data.currentWeaponId(),
                writeJson(data.materials()),
                writeJson(data.specialItems()),
                writeJson(data.weaponInventory()),
                writeJson(data.lockedWeaponIds()),
                writeJson(data.ownedWeaponIds()),
                writeJson(data.unlockedWeaponShop()),
                writeJson(data.discoveredWeaponIds()),
                data.highestReachedWeaponId(),
                writeJson(data.pityStacks()),
                data.updatedAt()
        );
        applyToEntity(entity, data);
        return entity;
    }

    private void applyToEntity(PlayerSaveEntity entity, PlayerSaveData data) {
        entity.setCurrentWeaponId(data.currentWeaponId());
        entity.setMaterialsJson(writeJson(data.materials()));
        entity.setSpecialItemsJson(writeJson(data.specialItems()));
        // Count/id columns are kept in sync for logs and old tooling; instances are the source of truth.
        entity.setWeaponInventoryJson(writeJson(data.weaponInventory()));
        entity.setLockedWeaponIdsJson(writeJson(data.lockedWeaponIds()));
        entity.setOwnedWeaponIdsJson(writeJson(data.ownedWeaponIds()));
        entity.setWeaponsJson(writeJson(data.weapons()));
        entity.setEquippedInstanceId(data.equippedInstanceId());
        entity.setNextInstanceId(data.nextInstanceId());
        entity.setUnlockedLineagesJson(writeJson(data.unlockedLineages()));
        entity.setStorageJson(writeJson(data.storage()));
        entity.setUnlockedWeaponShopJson(writeJson(data.unlockedWeaponShop()));
        entity.setDiscoveredWeaponIdsJson(writeJson(data.discoveredWeaponIds()));
        entity.setHighestReachedWeaponId(data.highestReachedWeaponId());
        entity.setPityStacksJson(writeJson(data.pityStacks()));
        entity.setUpdatedAt(data.updatedAt());
    }

    private StorageState readStorage(String json) {
        if (json == null || json.isBlank() || json.equals("{}")) {
            return StorageState.EMPTY;
        }
        try {
            return objectMapper.readValue(json, StorageState.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to parse save storage", ex);
        }
    }

    private List<WeaponInstance> readWeapons(String json) {
        try {
            return objectMapper.readValue(json, WEAPON_LIST_TYPE);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to parse save weapons", ex);
        }
    }

    private Map<String, Integer> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_INTEGER_TYPE);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to parse save data map", ex);
        }
    }

    private Map<String, Long> readLongMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, MAP_LONG_TYPE);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to parse save data map", ex);
        }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, LIST_STRING_TYPE);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to parse save data list", ex);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to serialize save data", ex);
        }
    }
}
