package com.swordforge.application.idle;

import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.idle.IdleIncomeStateEntity;
import com.swordforge.domain.idle.IdleIncomeStateRepository;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Idle gold from the sword striking the seal stone (plan/08 골드 성장 곡선, plan/04).
 * One strike per second; gold per strike = attack power × region bonus (+10% per region from region 2).
 * Time is server time, capped per claim.
 */
@Service
public class IdleIncomeService {

    private static final int MAX_CLAIM_SECONDS = 3600;
    /** Region bonus in tenths: region 1 = 10 (×1.0), region 2 = 11 (×1.1) ... */
    private static final int REGION_BONUS_BASE_TENTHS = 10;
    /** Until the hunting grounds (서버 작업 5단계) store a region per player, everyone strikes in region 1. */
    public static final int DEFAULT_REGION = 1;

    private final IdleIncomeStateRepository idleIncomeStateRepository;
    private final PlayerSaveService playerSaveService;
    private final WeaponCatalogService weaponCatalogService;
    private final EconomyLogService economyLogService;

    public IdleIncomeService(
            IdleIncomeStateRepository idleIncomeStateRepository,
            PlayerSaveService playerSaveService,
            WeaponCatalogService weaponCatalogService,
            EconomyLogService economyLogService
    ) {
        this.idleIncomeStateRepository = idleIncomeStateRepository;
        this.playerSaveService = playerSaveService;
        this.weaponCatalogService = weaponCatalogService;
        this.economyLogService = economyLogService;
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
        long damage = strikes <= 0 ? 0L : Math.multiplyExact(weapon.attackPower(), strikes);
        long goldGained = goldFor(weapon.attackPower(), region, strikes);

        PlayerSaveData updatedSave = currentSave;
        if (goldGained > 0) {
            updatedSave = playerSaveService.mutate(userId, save -> save.withMaterials(playerSaveService.addGold(save.materials(), goldGained)));
            economyLogService.logMaterialDeltas(
                    userId,
                    "idle_gold_claim",
                    weapon.id(),
                    Map.of(PlayerSaveService.GOLD_MATERIAL_ID, goldGained),
                    updatedSave.materials(),
                    Map.of(
                            "weaponId", weapon.id(),
                            "attackPower", weapon.attackPower(),
                            "region", region,
                            "strikes", strikes,
                            "damage", damage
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
                now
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
            Instant lastClaimedAt
    ) {
    }
}
