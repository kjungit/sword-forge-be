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
 *   <li>Same grade as the target: +0.5%p per stage of the support sword.</li>
 *   <li>One grade lower: +0.2%p per stage. Two or more grades lower: rejected.</li>
 *   <li>Support bonus is capped at +10%p and cannot push the final rate above 95%.</li>
 *   <li>Locked swords, starters and the equipped sword cannot be used.</li>
 * </ul>
 */
@Service
public class EnhanceSupportService {

    public static final int MAX_SUPPORT_WEAPONS = 3;
    static final double SAME_GRADE_BONUS_PER_STAGE = 0.005;
    static final double LOWER_GRADE_BONUS_PER_STAGE = 0.002;
    static final double MAX_SUPPORT_BONUS = 0.10;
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
            double perStage;
            if (gradeGap <= 0) {
                perStage = SAME_GRADE_BONUS_PER_STAGE;
            } else if (gradeGap == 1) {
                perStage = LOWER_GRADE_BONUS_PER_STAGE;
            } else {
                throw new IllegalArgumentException("support weapon grade is too low: " + instance.weaponId());
            }
            bonus += perStage * weapon.stage();
        }
        return new SupportEvaluation(List.copyOf(instanceIds), Math.min(MAX_SUPPORT_BONUS, bonus));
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
