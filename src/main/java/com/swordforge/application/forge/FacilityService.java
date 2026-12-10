package com.swordforge.application.forge;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.forge.ForgeFacilityEntity;
import com.swordforge.domain.forge.ForgeFacilityRepository;
import com.swordforge.domain.raid.RaidRecordEntity;
import com.swordforge.domain.raid.RaidRecordRepository;
import com.swordforge.domain.save.PlayerSaveData;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 대장간 시설 (plan/05): growth that survives a broken sword. Lv 1~25; the effect is level × perLevel
 * (흑옥로 stage enhance +0.2%p, 천근 모루 option refine +0.6%p, 영천 담금질통 idle gold and materials +2%,
 * 혼백 제단 essence chance +1%p). A facility opens with Lv 1 when its region's raid boss falls at stage 1
 * (흑옥로 from the start). Upgrades cost gold and the material of the level's band.
 */
@Service
public class FacilityService {

    private final ObjectMapper objectMapper;
    private final ForgeFacilityRepository repository;
    private final RaidRecordRepository raidRecordRepository;
    private final PlayerSaveService playerSaveService;
    private final EconomyLogService economyLogService;
    private Catalog catalog;

    public FacilityService(ObjectMapper objectMapper, ForgeFacilityRepository repository, RaidRecordRepository raidRecordRepository,
                           PlayerSaveService playerSaveService, EconomyLogService economyLogService) {
        this.objectMapper = objectMapper;
        this.repository = repository;
        this.raidRecordRepository = raidRecordRepository;
        this.playerSaveService = playerSaveService;
        this.economyLogService = economyLogService;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/facilities.json").getInputStream()) {
            catalog = objectMapper.readValue(in, Catalog.class);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load facilities", ex);
        }
    }

    public Catalog catalog() {
        return catalog;
    }

    public Facility facility(String id) {
        return catalog.facilities().stream().filter(f -> f.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown facility: " + id));
    }

    public boolean unlocked(String userId, String facilityId) {
        String boss = facility(facilityId).unlockBossId();
        return boss == null || raidRecordRepository.findById(RaidRecordEntity.keyOf(userId, boss))
                .map(r -> r.getHighestCleared() >= 1).orElse(false);
    }

    /** 0 while locked, otherwise 1..maxLevel. */
    public int level(String userId, String facilityId) {
        if (!unlocked(userId, facilityId)) {
            return 0;
        }
        return repository.findById(ForgeFacilityEntity.keyOf(userId, facilityId)).map(ForgeFacilityEntity::getLevel).orElse(1);
    }

    /** The facility's effect in its own unit (%p or %). */
    public double effect(String userId, String facilityId) {
        return level(userId, facilityId) * facility(facilityId).perLevel();
    }

    /** 흑옥로: added to stage enhance chances (0..1). */
    public double enhanceBonus(String userId) {
        return userId == null ? 0.0 : effect(userId, "furnace") / 100.0;
    }

    /** 천근 모루: added to option refine chances (0..1). */
    public double refineBonus(String userId) {
        return effect(userId, "anvil") / 100.0;
    }

    /** 영천 담금질통: idle gold and material, percent. */
    public double idlePercent(String userId) {
        return effect(userId, "quench_tank");
    }

    /** 혼백 제단: added to the essence drop chance (0..1). */
    public double essenceBonus(String userId) {
        return effect(userId, "soul_altar") / 100.0;
    }

    public Cost costFor(int level) {
        Catalog.UpgradeCost c = catalog.upgradeCost();
        long gold = (long) Math.floor(c.goldBase() * Math.pow(c.goldGrowth(), level - 1));
        String material = c.materialByBand().get(Math.min(c.materialByBand().size() - 1, (level - 1) / 3));
        long amount = c.materialBase() + (long) c.materialPerLevel() * level;
        return new Cost(gold, material, amount);
    }

    public List<FacilityStatus> status(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        List<FacilityStatus> result = new ArrayList<>();
        for (Facility f : catalog.facilities()) {
            int level = level(userId, f.id());
            boolean max = level >= catalog.maxLevel();
            Cost cost = level == 0 || max ? null : costFor(level);
            boolean affordable = cost != null && playerSaveService.goldOf(save.materials()) >= cost.gold()
                    && PlayerSaveService.amountOf(save.materials(), cost.materialId()) >= cost.materialAmount();
            result.add(new FacilityStatus(f.id(), f.nameKo(), f.effect(), f.unit(), f.unlockBossId(), level > 0, level,
                    catalog.maxLevel(), level * f.perLevel(), max || level == 0 ? null : (level + 1) * f.perLevel(), cost, affordable));
        }
        return result;
    }

    @Transactional
    public FacilityStatus upgrade(String userId, String facilityId) {
        facility(facilityId);
        int level = level(userId, facilityId);
        if (level == 0) {
            throw new IllegalArgumentException("facility is locked: " + facilityId);
        }
        if (level >= catalog.maxLevel()) {
            throw new IllegalArgumentException("facility is at the max level: " + facilityId);
        }
        Cost cost = costFor(level);
        Map<String, Long> spend = new LinkedHashMap<>();
        spend.put(PlayerSaveService.GOLD_MATERIAL_ID, cost.gold());
        spend.put(cost.materialId(), cost.materialAmount());
        PlayerSaveData updated = playerSaveService.mutate(userId,
                save -> save.withMaterials(PlayerSaveService.deductMaterials(save.materials(), spend)));
        ForgeFacilityEntity entity = repository.findById(ForgeFacilityEntity.keyOf(userId, facilityId))
                .orElseGet(() -> new ForgeFacilityEntity(userId, facilityId));
        entity.setLevel(level + 1);
        repository.save(entity);
        Map<String, Long> deltas = new LinkedHashMap<>();
        spend.forEach((k, v) -> deltas.put(k, -v));
        economyLogService.logMaterialDeltas(userId, "facility_upgrade", facilityId, deltas, updated.materials(),
                Map.of("facility", facilityId, "level", level + 1));
        return status(userId).stream().filter(s -> s.id().equals(facilityId)).findFirst().orElseThrow();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Catalog(int maxLevel, UpgradeCost upgradeCost, List<Facility> facilities) {
        public record UpgradeCost(long goldBase, double goldGrowth, long materialBase, int materialPerLevel,
                                  List<String> materialByBand) {
        }
    }

    public record Facility(String id, String nameKo, String effect, double perLevel, String unit, String unlockBossId) {
    }

    public record Cost(long gold, String materialId, long materialAmount) {
    }

    /** value / nextValue in the facility's unit; nextCost null while locked or at the max level. */
    public record FacilityStatus(String id, String nameKo, String effect, String unit, String unlockBossId, boolean unlocked,
                                 int level, int maxLevel, double value, Double nextValue, Cost nextCost, boolean affordable) {
    }
}
