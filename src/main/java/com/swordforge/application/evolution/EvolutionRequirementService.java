package com.swordforge.application.evolution;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.evolution.EvolutionRequirementDefinition;
import com.swordforge.domain.weapon.Grade;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class EvolutionRequirementService {

    private static final TypeReference<List<EvolutionRequirementDefinition>> REQUIREMENT_LIST_TYPE = new TypeReference<>() {};
    private final ObjectMapper objectMapper;
    private final WeaponCatalogService weaponCatalogService;
    private Map<String, EvolutionRequirementDefinition> requirementBySlotId = Map.of();

    public EvolutionRequirementService(ObjectMapper objectMapper, WeaponCatalogService weaponCatalogService) {
        this.objectMapper = objectMapper;
        this.weaponCatalogService = weaponCatalogService;
    }

    @PostConstruct
    void loadRequirements() {
        try (InputStream inputStream = new ClassPathResource("data/evolution_requirements.json").getInputStream()) {
            List<EvolutionRequirementDefinition> definitions = objectMapper.readValue(inputStream, REQUIREMENT_LIST_TYPE);
            LinkedHashMap<String, EvolutionRequirementDefinition> indexed = new LinkedHashMap<>();
            for (EvolutionRequirementDefinition definition : definitions) {
                if (indexed.putIfAbsent(definition.fromSlotId(), definition) != null) {
                    throw new IllegalStateException("duplicate evolution requirement slot: " + definition.fromSlotId());
                }
            }
            requirementBySlotId = Map.copyOf(indexed);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load evolution requirements", ex);
        }
    }

    public boolean exists(String weaponId) {
        return requirementBySlotId.containsKey(WeaponIds.slotOf(weaponId));
    }

    /** The requirement for one sword with {lineage}/{gate} filled in. */
    public ResolvedRequirement resolve(String weaponId) {
        WeaponDefinition source = weaponCatalogService.findById(weaponId);
        EvolutionRequirementDefinition definition = requirementBySlotId.get(source.slotId());
        if (definition == null) {
            throw new IllegalArgumentException("unknown evolution requirement weapon id: " + weaponId);
        }
        String lineage = source.lineage();
        String gate = weaponCatalogService.findLineage(lineage).gateLineage();
        Map<String, Integer> weapons = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : definition.requiredWeapons().entrySet()) {
            String key = entry.getKey().replace("{lineage}", lineage).replace("{gate}", gate);
            weapons.merge(key, entry.getValue(), Integer::sum);
        }
        WeaponDefinition target = weaponCatalogService.findFirstByGrade(lineage, Grade.from(definition.toGrade()));
        return new ResolvedRequirement(source.id(), target.id(), Map.copyOf(weapons), Map.copyOf(definition.requiredMaterials()));
    }

    public record ResolvedRequirement(
            String fromWeaponId,
            String toWeaponId,
            Map<String, Integer> requiredWeapons,
            Map<String, Integer> requiredMaterials
    ) {
    }
}
