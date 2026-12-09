package com.swordforge.application.idle;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.idle.IdleIncomeStateEntity;
import com.swordforge.domain.idle.IdleIncomeStateRepository;
import com.swordforge.domain.idle.RegionMaterials;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Idle income from the sword striking the seal stone (plan/08 골드 성장 곡선, plan/04 사냥터).
 * One strike per second; gold per strike = attack power × region bonus (+10% per region from region 2).
 * The region also drops its main material: one per {@link #MATERIAL_SECONDS} seconds, the remainder carried to
 * the next claim (2026-12-08: an enhancement no longer leaves the previous sword, so materials come from here).
 * Time is server time, capped per claim.
 */
@Service
public class IdleIncomeService {

    private static final int MAX_CLAIM_SECONDS = 3600;
    /** Region bonus in tenths: region 1 = 10 (×1.0), region 2 = 11 (×1.1) ... */
    private static final int REGION_BONUS_BASE_TENTHS = 10;
    /** Until the hunting grounds (서버 작업 5단계) store a region per player, everyone strikes in region 1. */
    public static final int DEFAULT_REGION = 1;
    /** Idle seconds per region material (draft, simulate_balance.py --material-seconds). */
    public static final long MATERIAL_SECONDS = 30;

    private final IdleIncomeStateRepository idleIncomeStateRepository;
    private final PlayerSaveService playerSaveService;
    private final WeaponCatalogService weaponCatalogService;
    private final EconomyLogService economyLogService;
    private final com.swordforge.application.option.OptionCatalogService optionCatalogService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.codex.CodexService codexService;

    public IdleIncomeService(
            IdleIncomeStateRepository idleIncomeStateRepository,
            PlayerSaveService playerSaveService,
            WeaponCatalogService weaponCatalogService,
            EconomyLogService economyLogService,
            com.swordforge.application.option.OptionCatalogService optionCatalogService
    ) {
        this.optionCatalogService = optionCatalogService;
        this.idleIncomeStateRepository = idleIncomeStateRepository;
        this.playerSaveService = playerSaveService;
        this.weaponCatalogService = weaponCatalogService;
        this.economyLogService = economyLogService;
    }

    /**
     * Idle gold with the equipped sword's options: 예기 raises attack power, 재물운 raises the gold
     * (each rounded down). Material drop (수확) and the combat options wait for hunting grounds and raids.
     */
    public static long goldWithOptions(long attackPower, int region, long strikes, double attackPercent, double goldPercent) {
        long attack = (long) Math.floor(attackPower * (100.0 + attackPercent) / 100.0);
        long gold = goldFor(attack, region, strikes);
        return (long) Math.floor(gold * (100.0 + goldPercent) / 100.0);
    }

    /** Gold for one strike: attack power × region bonus (region 1 ×1.0, each later region +10%), rounded down. */
    public static long goldPerStrike(long attackPower, int region) {
        if (region < 1) {
            throw new IllegalArgumentException("region must be 1 or more: " + region);
        }
        long tenths = REGION_BONUS_BASE_TENTHS + (region - 1L);
        return Math.multiplyExact(attackPower, tenths) / REGION_BONUS_BASE_TENTHS;
    }

    /** Gold for a number of strikes. */
    public static long goldFor(long attackPower, int region, long strikes) {
        return strikes <= 0 ? 0L : Math.multiplyExact(goldPerStrike(attackPower, region), strikes);
    }

    @Transactional
    public IdleClaimResult claim(String userId) {
        Instant now = Instant.now();
        PlayerSaveData currentSave = playerSaveService.getOrCreate(userId);
        WeaponDefinition weapon = weaponCatalogService.findById(currentSave.currentWeaponId());
        IdleIncomeStateEntity state = idleIncomeStateRepository.findById(userId)
                .orElseGet(() -> new IdleIncomeStateEntity(userId, now.minusSeconds(1)));

        int region = DEFAULT_REGION;
        long strikes = Math.min(MAX_CLAIM_SECONDS, elapsedSeconds(state.getLastClaimedAt(), now));
        var sword = currentSave.require(currentSave.equippedInstanceId());
        double attackPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "attack_percent");
        // 재물운 options plus the codex's permanent idle gold bonus (full lineages)
        double goldPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "idle_gold_percent")
                + codexService.bonuses(userId).idleGoldPercent();
        long attack = (long) Math.floor(weapon.attackPower() * (100.0 + attackPercent) / 100.0);
        long damage = strikes <= 0 ? 0L : Math.multiplyExact(attack, strikes);
        long goldGained = goldWithOptions(weapon.attackPower(), region, strikes, attackPercent, goldPercent);
        String materialId = RegionMaterials.of(region);
        long progress = state.getMaterialProgressSeconds() + strikes;
        long materialGained = progress / MATERIAL_SECONDS;
        state.setMaterialProgressSeconds(progress % MATERIAL_SECONDS);

        PlayerSaveData updatedSave = currentSave;
        if (goldGained > 0 || materialGained > 0) {
            Map<String, Long> gained = new java.util.LinkedHashMap<>();
            if (goldGained > 0) gained.put(PlayerSaveService.GOLD_MATERIAL_ID, goldGained);
            if (materialGained > 0) gained.put(materialId, materialGained);
            updatedSave = playerSaveService.mutate(userId, save -> save.withMaterials(playerSaveService.mergeMaterials(save.materials(), gained)));
            economyLogService.logMaterialDeltas(
                    userId,
                    "idle_gold_claim",
                    weapon.id(),
                    gained,
                    updatedSave.materials(),
                    Map.of(
                            "weaponId", weapon.id(),
                            "attackPower", weapon.attackPower(),
                            "region", region,
                            "strikes", strikes,
                            "damage", damage,
                            "attackPercent", attackPercent,
                            "goldPercent", goldPercent
                    )
            );
        }

        state.setLastClaimedAt(now);
        idleIncomeStateRepository.save(state);

        return new IdleClaimResult(
                userId,
                weapon.id(),
                region,
                strikes,
                damage,
                goldGained,
                playerSaveService.goldOf(updatedSave.materials()),
                materialId,
                materialGained,
                PlayerSaveService.amountOf(updatedSave.materials(), materialId),
                now,
                attackPercent,
                goldPercent
        );
    }

    private long elapsedSeconds(Instant lastClaimedAt, Instant now) {
        if (lastClaimedAt == null || lastClaimedAt.isAfter(now)) {
            return 0L;
        }
        return Math.max(0L, Duration.between(lastClaimedAt, now).toSeconds());
    }

    public record IdleClaimResult(
            String userId,
            String weaponId,
            int region,
            // One strike per second of server time since the last claim, capped at an hour.
            long strikes,
            // attackPower × strikes (shown on the stone; the region bonus applies to gold only).
            long damage,
            long goldGained,
            long totalGold,
            // The region's material: gained this claim and owned after it.
            String materialId,
            long materialGained,
            long totalMaterial,
            Instant lastClaimedAt,
            // The equipped sword's 예기 (attack %) and 재물운 (idle gold %) options.
            double attackPercent,
            double goldPercent
    ) {
    }
}
