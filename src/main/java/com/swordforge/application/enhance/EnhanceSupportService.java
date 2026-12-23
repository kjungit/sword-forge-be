package com.swordforge.application.enhance;

import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponStorageService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Stored swords fed into a stage enhancement as "support materials".
 * Each sword adds a success-rate bonus and is consumed whatever the outcome.
 *
 * <p>Rules (draft values, tune with the balance simulator):
 * <ul>
 *   <li>At most {@value #MAX_SUPPORT_WEAPONS} swords per attempt, any lineage.</li>
 *   <li>+2%p per sword (UI mockup "보조 검 +2%씩"), so at most +6%p.</li>
 *   <li>Same grade or one grade lower than the target. Two or more grades lower: rejected.</li>
 *   <li>Support cannot push the final rate above 95%.</li>
 *   <li>Locked swords, starters and the equipped sword cannot be used.</li>
 * </ul>
 */
@Service
public class EnhanceSupportService {

    public static final int MAX_SUPPORT_WEAPONS = 3;
    static final double BONUS_PER_SWORD = 0.02;
    static final double SUPPORT_RATE_CAP = 0.95;

    private final WeaponCatalogService weaponCatalogService;
    private final WeaponStorageService weaponStorageService;

    public EnhanceSupportService(WeaponCatalogService weaponCatalogService, WeaponStorageService weaponStorageService) {
        this.weaponCatalogService = weaponCatalogService;
        this.weaponStorageService = weaponStorageService;
    }

    /** Validates the requested support instances and returns the bonus. */
    public SupportEvaluation evaluate(WeaponDefinition target, PlayerSaveData save, List<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return new SupportEvaluation(List.of(), 0.0);
        }
        if (instanceIds.size() > MAX_SUPPORT_WEAPONS) {
            throw new IllegalArgumentException("too many support weapons: max " + MAX_SUPPORT_WEAPONS);
        }
        List<WeaponInstance> support = weaponStorageService.requireSpare(save, instanceIds, "support material");
        double bonus = 0.0;
        for (WeaponInstance instance : support) {
            WeaponDefinition weapon = weaponCatalogService.findById(instance.weaponId());
            int gradeGap = target.grade().ordinal() - weapon.grade().ordinal();
            if (gradeGap > 1) {
                throw new IllegalArgumentException("support weapon grade is too low: " + instance.weaponId());
            }
            bonus += BONUS_PER_SWORD;
        }
        return new SupportEvaluation(List.copyOf(instanceIds), bonus);
    }

    /** Final threshold: support may raise the rate but never above 95% (an already higher base rate is kept). */
    public double applyBonus(double thresholdWithoutSupport, double supportBonus) {
        if (supportBonus <= 0.0) {
            return thresholdWithoutSupport;
        }
        return Math.max(thresholdWithoutSupport, Math.min(SUPPORT_RATE_CAP, thresholdWithoutSupport + supportBonus));
    }

    public record SupportEvaluation(List<Long> supportInstanceIds, double bonus) {
    }
}
