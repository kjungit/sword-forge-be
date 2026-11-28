package com.swordforge.application.evolution;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class EvolutionService {

    private static final String OR_HIGHER = "_or_higher";

    private final WeaponCatalogService weaponCatalogService;
    private final EvolutionRequirementService evolutionRequirementService;
    private final PlayerSaveService playerSaveService;
    private final WeaponStorageService weaponStorageService;
    private final EconomyLogService economyLogService;

    public EvolutionService(
            WeaponCatalogService weaponCatalogService,
            EvolutionRequirementService evolutionRequirementService,
            PlayerSaveService playerSaveService,
            WeaponStorageService weaponStorageService,
            EconomyLogService economyLogService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.evolutionRequirementService = evolutionRequirementService;
        this.playerSaveService = playerSaveService;
        this.weaponStorageService = weaponStorageService;
        this.economyLogService = economyLogService;
    }

    public EvolutionPreview preview(String fromWeaponId) {
        return preview(null, fromWeaponId);
    }

    /** With a user, also returns the instances the server would pick (lowest stage first), or none if short. */
    public EvolutionPreview preview(String userId, String fromWeaponId) {
        EvolutionRequirementService.ResolvedRequirement requirement = evolutionRequirementService.resolve(fromWeaponId);
        List<Long> recommended = List.of();
        List<RequirementStatus> checklist = new ArrayList<>();
        if (userId != null && !userId.isBlank()) {
            PlayerSaveData save = playerSaveService.getOrCreate(userId);
            try {
                recommended = pickMaterials(save, requirement.requiredWeapons(), null);
            } catch (IllegalArgumentException ex) {
                recommended = List.of();
            }
            List<WeaponInstance> spare = save.weapons().stream().filter(w -> weaponStorageService.isSpare(save, w)).toList();
            for (Map.Entry<String, Integer> entry : requirement.requiredWeapons().entrySet()) {
                checklist.add(new RequirementStatus("weapon", entry.getKey(), entry.getValue(),
                        (int) spare.stream().filter(w -> matches(entry.getKey(), w)).count()));
            }
            for (Map.Entry<String, Integer> entry : requirement.requiredMaterials().entrySet()) {
                checklist.add(new RequirementStatus("material", entry.getKey(), entry.getValue(),
                        save.materials().getOrDefault(entry.getKey(), 0)));
            }
        }
        return new EvolutionPreview(
                requirement.fromWeaponId(),
                requirement.toWeaponId(),
                requirement.requiredWeapons(),
                requirement.requiredMaterials(),
                recommended,
                List.copyOf(checklist)
        );
    }

    @Transactional
    public EvolutionResult evolve(String userId) {
        return evolve(userId, null);
    }

    /**
     * Evolves the equipped sword. The equipped instance keeps its id and becomes the first sword of the next
     * grade; no remnant is left. Material swords are the given instances, or picked lowest stage first.
     */
    @Transactional
    public EvolutionResult evolve(String userId, List<Long> materialInstanceIds) {
        PlayerSaveData currentSave = playerSaveService.getOrCreate(userId);
        WeaponInstance equipped = currentSave.equipped()
                .orElseThrow(() -> new IllegalArgumentException("no equipped weapon"));
        EvolutionRequirementService.ResolvedRequirement requirement = evolutionRequirementService.resolve(equipped.weaponId());
        WeaponDefinition source = weaponCatalogService.findById(requirement.fromWeaponId());
        String targetId = requirement.toWeaponId();
        List<Long> consumed = pickMaterials(currentSave, requirement.requiredWeapons(), materialInstanceIds);
        Map<String, Integer> consumedWeapons = new LinkedHashMap<>();
        for (Long id : consumed) {
            consumedWeapons.merge(currentSave.require(id).weaponId(), 1, Integer::sum);
        }

        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            if (save.equippedInstanceId() != equipped.instanceId()) {
                throw new IllegalArgumentException("equipped weapon changed");
            }
            Map<String, Integer> materials = deductMaterials(save.materials(), requirement.requiredMaterials());
            PlayerSaveData next = weaponStorageService.remove(save, consumed).withMaterials(materials);
            WeaponInstance evolved = equipped.withWeaponId(targetId).withForm(WeaponInstance.FORM_BASE).withStarter(false);
            next = weaponStorageService.replace(next, evolved).withEquipped(evolved.instanceId());
            next = next.withProgress(
                    playerSaveService.appendUnique(next.unlockedWeaponShop(), targetId),
                    playerSaveService.appendUnique(next.discoveredWeaponIds(), targetId),
                    targetId
            );
            return next.withPityStacks(playerSaveService.resetPityStack(next.pityStacks(), source.grade().code()));
        });
        economyLogService.logMaterialDeltas(
                userId,
                "evolution_material_cost",
                source.id(),
                negate(requirement.requiredMaterials()),
                updated.materials(),
                Map.of("fromWeaponId", source.id(), "toWeaponId", targetId, "consumedInstanceIds", consumed)
        );

        return new EvolutionResult(
                userId,
                equipped.instanceId(),
                source.id(),
                targetId,
                Map.copyOf(consumedWeapons),
                consumed,
                requirement.requiredMaterials(),
                updated.currentWeaponId()
        );
    }

    /**
     * Assigns material instances to the requirement. Exact ids are filled first, then
     * {@code _or_higher} ranges lowest stage first. Only spare instances (not equipped, locked or starter)
     * qualify. When the player chose instances, exactly those must be used.
     */
    private List<Long> pickMaterials(PlayerSaveData save, Map<String, Integer> required, List<Long> chosen) {
        List<WeaponInstance> pool;
        if (chosen != null) {
            pool = new ArrayList<>(weaponStorageService.requireSpare(save, chosen, "evolution material"));
        } else {
            pool = new ArrayList<>(save.weapons().stream().filter(weapon -> weaponStorageService.isSpare(save, weapon)).toList());
        }
        pool.sort(Comparator
                .comparing((WeaponInstance weapon) -> weaponCatalogService.findById(weapon.weaponId()), WeaponCatalogService.BY_GRADE_THEN_STAGE)
                .thenComparingLong(WeaponInstance::instanceId));

        Set<Long> picked = new LinkedHashSet<>();
        List<Map.Entry<String, Integer>> exact = required.entrySet().stream().filter(e -> !e.getKey().endsWith(OR_HIGHER)).toList();
        List<Map.Entry<String, Integer>> ranges = required.entrySet().stream().filter(e -> e.getKey().endsWith(OR_HIGHER)).toList();
        for (Map.Entry<String, Integer> entry : exact) {
            String weaponId = weaponCatalogService.findById(entry.getKey()).id();
            int remaining = entry.getValue();
            for (WeaponInstance weapon : pool) {
                if (remaining > 0 && !picked.contains(weapon.instanceId()) && weapon.weaponId().equals(weaponId)) {
                    picked.add(weapon.instanceId());
                    remaining--;
                }
            }
            if (remaining > 0) {
                throw new IllegalArgumentException("not enough weapons: " + weaponId);
            }
        }
        for (Map.Entry<String, Integer> entry : ranges) {
            WeaponDefinition base = weaponCatalogService.findById(
                    entry.getKey().substring(0, entry.getKey().length() - OR_HIGHER.length()));
            int remaining = entry.getValue();
            for (WeaponInstance weapon : pool) {
                if (remaining <= 0 || picked.contains(weapon.instanceId())) {
                    continue;
                }
                WeaponDefinition candidate = weaponCatalogService.findById(weapon.weaponId());
                if (candidate.lineage().equals(base.lineage())
                        && candidate.grade() == base.grade()
                        && candidate.stage() >= base.stage()) {
                    picked.add(weapon.instanceId());
                    remaining--;
                }
            }
            if (remaining > 0) {
                throw new IllegalArgumentException("not enough unlocked weapons for: " + entry.getKey());
            }
        }
        if (chosen != null && picked.size() != chosen.size()) {
            throw new IllegalArgumentException("chosen weapons do not match the evolution requirement");
        }
        return List.copyOf(picked);
    }

    /** Whether a spare instance satisfies one requirement key (exact id or {@code _or_higher} range). */
    private boolean matches(String key, WeaponInstance weapon) {
        WeaponDefinition candidate = weaponCatalogService.findById(weapon.weaponId());
        if (!key.endsWith(OR_HIGHER)) {
            return candidate.id().equals(weaponCatalogService.findById(key).id());
        }
        WeaponDefinition base = weaponCatalogService.findById(key.substring(0, key.length() - OR_HIGHER.length()));
        return candidate.lineage().equals(base.lineage()) && candidate.grade() == base.grade() && candidate.stage() >= base.stage();
    }

    private Map<String, Integer> deductMaterials(Map<String, Integer> currentMaterials, Map<String, Integer> cost) {
        Map<String, Integer> updated = new LinkedHashMap<>(currentMaterials);
        for (Map.Entry<String, Integer> entry : cost.entrySet()) {
            int current = updated.getOrDefault(entry.getKey(), 0);
            if (current < entry.getValue()) {
                throw new IllegalArgumentException("not enough materials: " + entry.getKey());
            }
            int next = current - entry.getValue();
            if (next <= 0) {
                updated.remove(entry.getKey());
            } else {
                updated.put(entry.getKey(), next);
            }
        }
        return Map.copyOf(updated);
    }

    private Map<String, Integer> negate(Map<String, Integer> values) {
        Map<String, Integer> negated = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : values.entrySet()) {
            negated.put(entry.getKey(), -entry.getValue());
        }
        return Map.copyOf(negated);
    }

    public record EvolutionPreview(
            String fromWeaponId,
            String toWeaponId,
            Map<String, Integer> requiredWeapons,
            Map<String, Integer> requiredMaterials,
            List<Long> recommendedInstanceIds,
            // With a user: per requirement, how many the player has (spare swords only: not equipped, locked or starter).
            List<RequirementStatus> checklist
    ) {
    }

    public record RequirementStatus(String kind, String id, int required, int owned) {
    }

    public record EvolutionResult(
            String userId,
            long instanceId,
            String fromWeaponId,
            String toWeaponId,
            Map<String, Integer> consumedWeapons,
            List<Long> consumedInstanceIds,
            Map<String, Integer> consumedMaterials,
            String equippedWeaponId
    ) {
    }
}
