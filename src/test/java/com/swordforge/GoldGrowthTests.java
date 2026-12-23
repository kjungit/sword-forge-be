package com.swordforge;

import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.idle.IdleIncomeService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.shop.WeaponPurchaseService;
import com.swordforge.domain.economy.EconomyTransactionLogEntity;
import com.swordforge.domain.economy.EconomyTransactionLogRepository;
import com.swordforge.domain.enhance.EnhanceOutcome;
import com.swordforge.domain.idle.IdleIncomeStateEntity;
import com.swordforge.domain.idle.IdleIncomeStateRepository;
import com.swordforge.domain.save.PlayerSaveData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * plan/08 골드·공격력 성장 곡선: gold amounts are 64-bit, and idle gold is attack power × region bonus × strikes.
 */
@SpringBootTest
class GoldGrowthTests {

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private EnhanceService enhanceService;

    @Autowired
    private WeaponPurchaseService weaponPurchaseService;

    @Autowired
    private IdleIncomeService idleIncomeService;

    @Autowired
    private IdleIncomeStateRepository idleIncomeStateRepository;

    @Autowired
    private EconomyTransactionLogRepository economyTransactionLogRepository;

    @Test
    void goldPerStrikeIsAttackTimesRegionBonus() {
        Assertions.assertEquals(18, IdleIncomeService.goldPerStrike(18, 1));
        // +10% per region from region 2, rounded down
        Assertions.assertEquals(19, IdleIncomeService.goldPerStrike(18, 2));
        Assertions.assertEquals(170, IdleIncomeService.goldPerStrike(100, 8));
        Assertions.assertEquals(18 * 60L, IdleIncomeService.goldFor(18, 1, 60));
        Assertions.assertEquals(0, IdleIncomeService.goldFor(18, 1, 0));
        // legendary_04 for a full hour does not overflow
        Assertions.assertEquals(560_000_000L * 3600L, IdleIncomeService.goldFor(560_000_000L, 1, 3600));
        Assertions.assertThrows(IllegalArgumentException.class, () -> IdleIncomeService.goldPerStrike(18, 0));
    }

    @Test
    void idleClaimPaysAttackPowerPerStrikeWithoutDivisor() {
        String userId = "gold-idle-claim";
        save(userId, "jade_normal_02", Map.of("gold", 0L), Map.of("jade_normal_01", 1, "jade_normal_02", 1));
        idleIncomeStateRepository.save(new IdleIncomeStateEntity(userId, Instant.now().minusSeconds(10)));

        IdleIncomeService.IdleClaimResult result = idleIncomeService.claim(userId);

        // normal_02 attack 18, region 1, one strike per second
        Assertions.assertEquals(1, result.region());
        Assertions.assertTrue(result.strikes() >= 10 && result.strikes() <= 11, "strikes " + result.strikes());
        Assertions.assertEquals(18L * result.strikes(), result.damage());
        Assertions.assertEquals(18L * result.strikes(), result.goldGained());
        Assertions.assertEquals(result.goldGained(), result.totalGold());
        Assertions.assertEquals(result.goldGained(), playerSaveService.goldOf(playerSaveService.getOrCreate(userId).materials()));
    }

    @Test
    void idleClaimDropsTheRegionMaterialAndCarriesTheRemainder() {
        String userId = "gold-idle-material";
        // 일반 5 meets region 1's recommended attack, so the speed is 1 × (1 + 수확 if the line rolled it)
        save(userId, "jade_normal_05", Map.of("gold", 0L), Map.of("jade_normal_01", 1, "jade_normal_05", 1));
        idleIncomeStateRepository.save(new IdleIncomeStateEntity(userId, Instant.now().minusSeconds(45)));

        IdleIncomeService.IdleClaimResult first = idleIncomeService.claim(userId);
        Assertions.assertEquals("cracked_iron_piece", first.materialId());
        double rate = first.materialRate();
        Assertions.assertTrue(rate >= 1.0, "rate " + rate);
        long progress = (long) Math.floor(first.strikes() * 1000.0 * rate);
        Assertions.assertEquals(progress / 30_000, first.materialGained());

        var state = idleIncomeStateRepository.findById(userId).orElseThrow();
        Assertions.assertEquals(progress % 30_000, state.getMaterialProgressMilli());
        state.setLastClaimedAt(Instant.now().minusSeconds(20));
        idleIncomeStateRepository.save(state);

        IdleIncomeService.IdleClaimResult second = idleIncomeService.claim(userId);
        long next = progress % 30_000 + (long) Math.floor(second.strikes() * 1000.0 * rate);
        Assertions.assertEquals(next / 30_000, second.materialGained());
        // plus whatever intruders dropped (a 20% roll per minute)
        Assertions.assertEquals(first.materialGained() + second.materialGained() + first.intruderMaterials() + second.intruderMaterials(),
                second.totalMaterial());
    }

    @Test
    void legendaryGoldPastTheIntRangeIsChargedSavedAndLogged() {
        String userId = "gold-legendary";
        long start = 3_000_000_000_000L;   // 3조
        save(userId, "jade_legendary_03", Map.of("gold", start), Map.of("jade_normal_01", 1, "jade_legendary_03", 1));

        EnhanceService.EnhanceResult result = enhanceService.attempt(userId, "jade_legendary_03", false, 0.0);

        Assertions.assertEquals(EnhanceOutcome.SUCCESS, result.outcome());
        Assertions.assertEquals(130_000_000_000L, result.goldCost());       // 1,300억
        Assertions.assertEquals(start - 130_000_000_000L, result.remainingGold());
        PlayerSaveData reloaded = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(start - 130_000_000_000L, playerSaveService.goldOf(reloaded.materials()));

        List<EconomyTransactionLogEntity> logs = economyTransactionLogRepository.findAll().stream()
                .filter(log -> log.getUserId().equals(userId) && log.getResourceId().equals("gold"))
                .toList();
        Assertions.assertEquals(1, logs.size());
        Assertions.assertEquals(-130_000_000_000L, logs.get(0).getAmount());
        Assertions.assertEquals(start - 130_000_000_000L, logs.get(0).getBalanceAfter());
    }

    @Test
    void legendarySalePaysMoreThanTheIntRange() {
        String userId = "gold-legendary-sale";
        save(userId, "jade_normal_01", Map.of(), Map.of("jade_normal_01", 1, "jade_legendary_04", 1));

        WeaponPurchaseService.SaleResult result = weaponPurchaseService.sell(userId, "jade_legendary_04", 1);

        Assertions.assertEquals(300_000_000_000L, result.totalGold());     // 3,000억 (plan/08 table)
        Assertions.assertEquals(300_000_000_000L, result.remainingGold());
    }

    private void save(String userId, String current, Map<String, Long> materials, Map<String, Integer> inventory) {
        List<String> ids = List.copyOf(inventory.keySet());
        playerSaveService.upsert(new PlayerSaveData(
                userId, current, materials, Map.of(), inventory, ids, ids, ids, current, Map.of(), Instant.now()));
    }
}
