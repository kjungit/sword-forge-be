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

    @org.springframework.beans.factory.annotation.Autowired
    private HuntingGroundService huntingGroundService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.economy.EconomyScaleService economyScaleService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.forge.FacilityService facilityService;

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

        // the chosen hunting ground; offline time counts up to maxOfflineHours (plan/04: 8 h)
        int region = state.getRegion();
        long strikes = Math.min(huntingGroundService.maxOfflineSeconds(), elapsedSeconds(state.getLastClaimedAt(), now));
        var sword = currentSave.require(currentSave.equippedInstanceId());
        double attackPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "attack_percent");
        // 재물운 options plus the codex's permanent idle gold bonus (full lineages)
        double goldPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "idle_gold_percent")
                + codexService.bonuses(userId).idleGoldPercent()
                + facilityService.idlePercent(userId);   // 영천 담금질통
        long attack = (long) Math.floor(weapon.attackPower() * (100.0 + attackPercent) / 100.0);
        long damage = strikes <= 0 ? 0L : Math.multiplyExact(attack, strikes);
        // the economy scale of this sword (economy.json): time to the next enhance grows with the sword
        long goldGained = economyScaleService.scaleGold(
                goldWithOptions(weapon.attackPower(), region, strikes, attackPercent, goldPercent), weapon.id());
        String materialId = huntingGroundService.ground(region).materialId();
        double harvest = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "material_drop_percent");
        double materialRate = huntingGroundService.materialRate(region, weapon.id(), attack, harvest)
                * (1 + facilityService.idlePercent(userId) / 100.0);   // 영천 담금질통
        long progress = state.getMaterialProgressMilli() + (long) Math.floor(strikes * 1000.0 * materialRate);
        long perMaterial = MATERIAL_SECONDS * 1000L;
        long materialGained = progress / perMaterial;
        state.setMaterialProgressMilli(progress % perMaterial);

        // 봉인석 균열 (plan/04): the stone breaks every stoneBreakSeconds at speed 1 (weakness ×1.3, slower below the
        // recommended attack) and each break gives the ground's chest.
        double stoneRate = huntingGroundService.materialRate(region, weapon.id(), attack, 0);
        long perBreak = huntingGroundService.catalog().stoneBreakSeconds() * 1000L;
        long stoneProgress = state.getStoneProgressMilli() + (long) Math.floor(strikes * 1000.0 * stoneRate);
        long stoneBreaks = stoneProgress / perBreak;
        state.setStoneProgressMilli(stoneProgress % perBreak);
        Map<String, Long> chestMaterials = new java.util.LinkedHashMap<>();
        Map<String, Integer> chestItems = new java.util.LinkedHashMap<>();
        var chest = huntingGroundService.ground(region).chest();
        if (stoneBreaks > 0 && chest != null) {
            chest.materials().forEach((id, amount) -> chestMaterials.merge(id, amount * stoneBreaks, Long::sum));
            for (long i = 0; i < stoneBreaks; i++) {
                for (Map.Entry<String, Double> chance : chest.chances().entrySet()) {
                    if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() < chance.getValue()) {
                        if (isItem(chance.getKey())) chestItems.merge(chance.getKey(), 1, Integer::sum);
                        else chestMaterials.merge(chance.getKey(), 1L, Long::sum);
                    }
                }
            }
        }

        // 침입자 (plan/04): the server rolls once per window whether an enemy of the region slipped out of the stone;
        // each one felled gives a little more of the region material. The client only plays it.
        var intruderRule = huntingGroundService.catalog().intruder();
        long intruderSeconds = state.getIntruderProgressSeconds() + strikes;
        long windows = intruderSeconds / intruderRule.windowSeconds();
        state.setIntruderProgressSeconds(intruderSeconds % intruderRule.windowSeconds());
        long intruders = 0;
        for (long i = 0; i < windows; i++) {
            if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() < intruderRule.chance()) intruders++;
        }
        var enemies = huntingGroundService.ground(region).enemies();
        String intruderEnemyId = intruders > 0 && enemies != null && !enemies.isEmpty()
                ? enemies.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(enemies.size())) : null;
        long intruderMaterials = intruders * intruderRule.materials();

        PlayerSaveData updatedSave = currentSave;
        if (goldGained > 0 || materialGained > 0 || stoneBreaks > 0 || intruderMaterials > 0) {
            Map<String, Long> gained = new java.util.LinkedHashMap<>();
            if (goldGained > 0) gained.put(PlayerSaveService.GOLD_MATERIAL_ID, goldGained);
            if (materialGained > 0) gained.put(materialId, materialGained);
            chestMaterials.forEach((id, amount) -> { if (amount > 0) gained.merge(id, amount, Long::sum); });
            if (intruderMaterials > 0) gained.merge(materialId, intruderMaterials, Long::sum);
            updatedSave = playerSaveService.mutate(userId, save -> {
                PlayerSaveData next = save.withMaterials(playerSaveService.mergeMaterials(save.materials(), gained));
                if (!chestItems.isEmpty()) {
                    Map<String, Integer> items = new java.util.LinkedHashMap<>(next.specialItems());
                    chestItems.forEach((id, amount) -> items.merge(id, amount, Integer::sum));
                    next = next.withSpecialItems(Map.copyOf(items));
                }
                return next;
            });
            if (!chestItems.isEmpty()) {
                economyLogService.logSpecialItemDeltas(userId, "seal_stone_chest", weapon.id(), chestItems,
                        updatedSave.specialItems(), Map.of("region", region, "breaks", stoneBreaks));
            }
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
                            "goldPercent", goldPercent,
                            "materialRate", materialRate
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
                goldPercent,
                materialRate,
                stoneBreaks,
                chestMaterials,
                chestItems,
                Math.floor(state.getStoneProgressMilli() * 1000.0 / perBreak) / 10.0,
                stoneRate * 100.0 / huntingGroundService.catalog().stoneBreakSeconds(),
                intruders,
                intruderEnemyId,
                intruderMaterials,
                huntingGroundService.maxOfflineSeconds()
        );
    }

    /** Moves to another hunting ground: settles the time so far in the old one first. */
    @Transactional
    public IdleClaimResult selectRegion(String userId, int region) {
        huntingGroundService.ground(region);
        if (!huntingGroundService.unlocked(userId, region)) {
            throw new IllegalArgumentException("hunting ground is locked: " + region);
        }
        IdleClaimResult settled = claim(userId);
        IdleIncomeStateEntity state = idleIncomeStateRepository.findById(userId).orElseThrow();
        state.setRegion(region);
        idleIncomeStateRepository.save(state);
        return settled;
    }

    /** The hunting grounds with this player's unlocks and the equipped sword's material speed in each. */
    public java.util.List<HuntingGroundService.GroundStatus> grounds(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        var sword = save.require(save.equippedInstanceId());
        WeaponDefinition weapon = weaponCatalogService.findById(sword.weaponId());
        double attackPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "attack_percent");
        double harvest = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "material_drop_percent");
        long attack = (long) Math.floor(weapon.attackPower() * (100.0 + attackPercent) / 100.0);
        double goldPercent = optionCatalogService.total(weapon.id(), sword.form(), sword.options(), "idle_gold_percent")
                + codexService.bonuses(userId).idleGoldPercent()
                + facilityService.idlePercent(userId);
        return huntingGroundService.status(userId, weapon.id(), attack, harvest, region -> economyScaleService.scaleGold(
                goldWithOptions(weapon.attackPower(), region, 3600, attackPercent, goldPercent), weapon.id()));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.item.SpecialItemCatalogService specialItemCatalogService;

    private boolean isItem(String id) {
        try {
            specialItemCatalogService.findById(id);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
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
            double goldPercent,
            // material speed here: weakness lineage, 수확, below the recommended attack
            double materialRate,
            // 봉인석: breaks in this claim and their chest rewards; crack now (0~100%) and its speed (%/s)
            long stoneBreaks,
            Map<String, Long> chestMaterials,
            Map<String, Integer> chestItems,
            double crackPercent,
            double crackPercentPerSecond,
            // 침입자: how many slipped out and were felled in this claim, one of them to show, their materials
            long intruders,
            String intruderEnemyId,
            long intruderMaterials,
            // idle income stops growing this many seconds after a claim (for the client's "full" reminder)
            long maxOfflineSeconds
    ) {
    }
}
