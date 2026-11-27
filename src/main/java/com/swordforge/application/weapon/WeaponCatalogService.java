package com.swordforge.application.weapon;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.LineageDefinition;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The 81 swords: data/weapons.json holds the 27 slots (stats, keyed by slot id) and
 * data/lineages.json the names per lineage. Same slot = same numbers in every lineage.
 * Lookups accept legacy ids without a lineage and read them as jade.
 */
@Service
public class WeaponCatalogService {

    private static final TypeReference<List<WeaponDefinition>> WEAPON_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<LineageDefinition>> LINEAGE_LIST_TYPE = new TypeReference<>() {};
    public static final Comparator<WeaponDefinition> BY_GRADE_THEN_STAGE = Comparator
            .comparing((WeaponDefinition weapon) -> weapon.grade().ordinal())
            .thenComparingInt(WeaponDefinition::stage);

    private final ObjectMapper objectMapper;
    private List<WeaponDefinition> slots = List.of();
    private Map<String, WeaponDefinition> slotById = Map.of();
    private List<WeaponDefinition> weapons = List.of();
    private Map<String, WeaponDefinition> weaponById = Map.of();
    private Map<String, LineageDefinition> lineageById = Map.of();

    public WeaponCatalogService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void loadWeaponCatalog() {
        List<WeaponDefinition> slotList = read("data/weapons.json", WEAPON_LIST_TYPE);
        LinkedHashMap<String, WeaponDefinition> indexedSlots = new LinkedHashMap<>();
        for (WeaponDefinition slot : slotList) {
            if (indexedSlots.putIfAbsent(slot.id(), slot) != null) {
                throw new IllegalStateException("duplicate weapon slot id: " + slot.id());
            }
        }

        List<LineageDefinition> lineageList = read("data/lineages.json", LINEAGE_LIST_TYPE);
        LinkedHashMap<String, LineageDefinition> indexedLineages = new LinkedHashMap<>();
        LinkedHashMap<String, WeaponDefinition> indexedWeapons = new LinkedHashMap<>();
        for (LineageDefinition lineage : lineageList) {
            if (!WeaponIds.isLineage(lineage.id())) {
                throw new IllegalStateException("unknown lineage id: " + lineage.id());
            }
            indexedLineages.put(lineage.id(), lineage);
            for (WeaponDefinition slot : indexedSlots.values()) {
                LineageDefinition.SwordName name = lineage.swords().get(slot.id());
                if (name == null) {
                    throw new IllegalStateException("lineage " + lineage.id() + " has no sword for slot " + slot.id());
                }
                String id = WeaponIds.of(lineage.id(), slot.id());
                indexedWeapons.put(id, new WeaponDefinition(
                        id,
                        name.nameKo(),
                        name.nameEn(),
                        slot.grade(),
                        slot.stage(),
                        slot.attackPower(),
                        slot.successRate(),
                        slot.failRate(),
                        slot.failureRewardGroup(),
                        slot.nextWeaponId() == null ? null : WeaponIds.of(lineage.id(), slot.nextWeaponId()),
                        slot.purchaseUnlockRequired(),
                        name.description(),
                        lineage.id(),
                        slot.id()
                ));
            }
        }
        this.slots = List.copyOf(indexedSlots.values());
        this.slotById = Map.copyOf(indexedSlots);
        this.weapons = List.copyOf(indexedWeapons.values());
        this.weaponById = Map.copyOf(indexedWeapons);
        this.lineageById = Map.copyOf(indexedLineages);
    }

    private <T> T read(String path, TypeReference<T> type) {
        try (InputStream inputStream = new ClassPathResource(path).getInputStream()) {
            return objectMapper.readValue(inputStream, type);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load " + path, ex);
        }
    }

    /** All 81 swords, lineage by lineage. */
    public List<WeaponDefinition> findAll() {
        return weapons;
    }

    /** The 27 slots from weapons.json (ids without lineage). Use for balance tables. */
    public List<WeaponDefinition> findAllSlots() {
        return slots;
    }

    public WeaponDefinition findById(String weaponId) {
        WeaponDefinition weapon = weaponById.get(WeaponIds.normalize(weaponId));
        if (weapon == null) {
            throw new IllegalArgumentException("unknown weapon id: " + weaponId);
        }
        return weapon;
    }

    public boolean exists(String weaponId) {
        return weaponId != null && weaponById.containsKey(WeaponIds.normalize(weaponId));
    }

    public boolean slotExists(String slotId) {
        return slotById.containsKey(slotId);
    }

    public List<WeaponDefinition> findByLineage(String lineage) {
        return weapons.stream().filter(weapon -> weapon.lineage().equals(lineage)).toList();
    }

    /** First sword of a grade in the jade lineage (legacy callers). */
    public WeaponDefinition findFirstByGrade(Grade grade) {
        return findFirstByGrade(WeaponIds.DEFAULT_LINEAGE, grade);
    }

    public WeaponDefinition findFirstByGrade(String lineage, Grade grade) {
        return weapons.stream()
                .filter(weapon -> weapon.lineage().equals(lineage) && weapon.grade() == grade)
                .min(BY_GRADE_THEN_STAGE)
                .orElseThrow(() -> new IllegalArgumentException("unknown grade: " + grade));
    }

    public List<LineageDefinition> findLineages() {
        return List.copyOf(lineageById.values());
    }

    public LineageDefinition findLineage(String lineage) {
        LineageDefinition definition = lineageById.get(lineage);
        if (definition == null) {
            throw new IllegalArgumentException("unknown lineage: " + lineage);
        }
        return definition;
    }
}
