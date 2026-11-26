package com.swordforge.application.enhance;

import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stored swords fed into a stage enhancement as "support materials".
 * Each sword adds a success-rate bonus and is consumed whatever the outcome.
 *
 * <p>Rules (draft values, tune with the balance simulator):
 * <ul>
 *   <li>At most {@value #MAX_SUPPORT_WEAPONS} swords per attempt.</li>
 *   <li>Same grade as the target: +0.5%p per stage of the support sword.</li>
 *   <li>One grade lower: +0.2%p per stage. Two or more grades lower: rejected.</li>
 *   <li>Support bonus is capped at +10%p and cannot push the final rate above 95%.</li>
 *   <li>Locked swords, the starter sword and the equipped copy cannot be used.</li>
 * </ul>
 */
@Service
public class EnhanceSupportService {

    public static final int MAX_SUPPORT_WEAPONS = 3;
    static final double SAME_GRADE_BONUS_PER_STAGE = 0.005;
    static final double LOWER_GRADE_BONUS_PER_STAGE = 0.002;
    static final double MAX_SUPPORT_BONUS = 0.10;
    static final double SUPPORT_RATE_CAP = 0.95;
    private static final String STARTER_WEAPON_ID = "normal_01";

    private final WeaponCatalogService weaponCatalogService;

    public EnhanceSupportService(WeaponCatalogService weaponCatalogService) {
        this.weaponCatalogService = weaponCatalogService;
    }

    /** Validates the requested support swords against the player's inventory and returns the bonus. */
    public SupportEvaluation evaluate(
            WeaponDefinition target,
            String currentWeaponId,
            Map<String, Integer> inventory,
            List<String> lockedWeaponIds,
            Map<String, Integer> requested
    ) {
        Map<String, Integer> support = normalize(requested);
        if (support.isEmpty()) {
            return new SupportEvaluation(Map.of(), 0.0);
        }
        int total = support.values().stream().mapToInt(Integer::intValue).sum();
        if (total > MAX_SUPPORT_WEAPONS) {
            throw new IllegalArgumentException("too many support weapons: max " + MAX_SUPPORT_WEAPONS);
        }
        Set<String> locked = lockedWeaponIds == null ? Set.of() : Set.copyOf(lockedWeaponIds);
        double bonus = 0.0;
        for (Map.Entry<String, Integer> entry : support.entrySet()) {
            String weaponId = entry.getKey();
            int amount = entry.getValue();
            WeaponDefinition weapon = weaponCatalogService.findById(weaponId);
            if (STARTER_WEAPON_ID.equals(weaponId)) {
                throw new IllegalArgumentException("starter weapon cannot be used as support material");
            }
            if (locked.contains(weaponId)) {
                throw new IllegalArgumentException("locked weapon cannot be used as support material: " + weaponId);
            }
            int owned = inventory.getOrDefault(weaponId, 0);
            int reserved = weaponId.equals(currentWeaponId) ? 1 : 0;
            if (owned - reserved < amount) {
                throw new IllegalArgumentException("not enough spare copies for support material: " + weaponId);
            }
            int gradeGap = target.grade().ordinal() - weapon.grade().ordinal();
            double perStage;
            if (gradeGap <= 0) {
                perStage = SAME_GRADE_BONUS_PER_STAGE;
            } else if (gradeGap == 1) {
                perStage = LOWER_GRADE_BONUS_PER_STAGE;
            } else {
                throw new IllegalArgumentException("support weapon grade is too low: " + weaponId);
            }
            bonus += perStage * weapon.stage() * amount;
        }
        return new SupportEvaluation(Map.copyOf(support), Math.min(MAX_SUPPORT_BONUS, bonus));
    }

    /** Final threshold: support may raise the rate but never above 95% (an already higher base rate is kept). */
    public double applyBonus(double thresholdWithoutSupport, double supportBonus) {
        if (supportBonus <= 0.0) {
            return thresholdWithoutSupport;
        }
        return Math.max(thresholdWithoutSupport, Math.min(SUPPORT_RATE_CAP, thresholdWithoutSupport + supportBonus));
    }

    public Map<String, Integer> consume(Map<String, Integer> inventory, Map<String, Integer> support) {
        Map<String, Integer> updated = new LinkedHashMap<>(inventory);
        for (Map.Entry<String, Integer> entry : support.entrySet()) {
            int next = updated.getOrDefault(entry.getKey(), 0) - entry.getValue();
            if (next < 0) {
                throw new IllegalArgumentException("not enough support weapon copies: " + entry.getKey());
            }
            if (next == 0) {
                updated.remove(entry.getKey());
            } else {
                updated.put(entry.getKey(), next);
            }
        }
        return Map.copyOf(updated);
    }

    private Map<String, Integer> normalize(Map<String, Integer> requested) {
        if (requested == null || requested.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : requested.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
                throw new IllegalArgumentException("support weapon amounts must be positive");
            }
            normalized.merge(entry.getKey(), entry.getValue(), Integer::sum);
        }
        return normalized;
    }

    public record SupportEvaluation(Map<String, Integer> supportWeapons, double bonus) {
    }
}
