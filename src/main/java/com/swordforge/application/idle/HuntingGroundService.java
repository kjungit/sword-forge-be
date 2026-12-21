package com.swordforge.application.idle;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.idle.IdleIncomeStateRepository;
import com.swordforge.domain.raid.RaidRecordEntity;
import com.swordforge.domain.raid.RaidRecordRepository;
import com.swordforge.domain.weapon.WeaponIds;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 사냥터 (plan/04): 8 regions. Region 1 is open; region N opens on stage 1 of the region N−1 raid boss.
 * The recommended attack is the region's raid boss reference sword. The region material comes faster with the
 * weakness lineage (+30%) and 수확, and slower below the recommended attack (in proportion, at least 25%).
 */
@Service
public class HuntingGroundService {

    private final ObjectMapper objectMapper;
    private final WeaponCatalogService weaponCatalogService;
    private final RaidRecordRepository raidRecordRepository;
    private final IdleIncomeStateRepository stateRepository;
    private Catalog catalog;
    private final Map<Integer, String> refSlotByRegion = new HashMap<>();

    public HuntingGroundService(ObjectMapper objectMapper, WeaponCatalogService weaponCatalogService,
                                RaidRecordRepository raidRecordRepository, IdleIncomeStateRepository stateRepository) {
        this.objectMapper = objectMapper;
        this.weaponCatalogService = weaponCatalogService;
        this.raidRecordRepository = raidRecordRepository;
        this.stateRepository = stateRepository;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/hunting_grounds.json").getInputStream();
             InputStream raids = new ClassPathResource("data/raids.json").getInputStream()) {
            catalog = objectMapper.readValue(in, Catalog.class);
            for (JsonNode boss : objectMapper.readTree(raids).path("bosses")) {
                refSlotByRegion.put(boss.path("region").asInt(), boss.path("refSlot").asText());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load hunting grounds", ex);
        }
    }

    public Catalog catalog() {
        return catalog;
    }

    public Ground ground(int region) {
        return catalog.grounds().stream().filter(g -> g.region() == region).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown hunting ground: " + region));
    }

    public long recommendedAttack(int region) {
        return weaponCatalogService.findById(WeaponIds.of(WeaponIds.DEFAULT_LINEAGE, refSlotByRegion.get(region))).attackPower();
    }

    public boolean unlocked(String userId, int region) {
        Ground ground = ground(region);
        if (ground.unlockBossId() == null) {
            return true;
        }
        return raidRecordRepository.findById(RaidRecordEntity.keyOf(userId, ground.unlockBossId()))
                .map(r -> r.getHighestCleared() >= 1)
                .orElse(false);
    }

    /** The player's chosen region (1 before choosing). */
    public int regionOf(String userId) {
        return stateRepository.findById(userId).map(s -> s.getRegion()).orElse(1);
    }

    /** Material speed: weakness ×1.3, 수확 %, below the recommended attack in proportion (floor 25%). */
    public double materialRate(int region, String weaponId, double attack, double harvestPercent) {
        Ground ground = ground(region);
        double rate = 1 + harvestPercent / 100.0;
        if (ground.weakness() != null && ground.weakness().equals(WeaponIds.lineageOf(weaponId))) {
            rate *= 1 + catalog.weaknessMaterialBonus();
        }
        double power = Math.min(1.0, attack / (double) recommendedAttack(region));
        return rate * Math.max(catalog.underpoweredFloor(), power);
    }

    public long maxOfflineSeconds() {
        return catalog.maxOfflineHours() * 3600L;
    }

    public List<GroundStatus> status(String userId, String weaponId, double attack, double harvestPercent,
                                     java.util.function.IntToLongFunction goldPerHour) {
        int selected = regionOf(userId);
        List<GroundStatus> result = new ArrayList<>();
        for (Ground g : catalog.grounds()) {
            boolean open = unlocked(userId, g.region());
            result.add(new GroundStatus(g.region(), g.nameKo(), g.weakness(), g.unlockBossId(), g.materialId(), open,
                    g.region() == selected, recommendedAttack(g.region()), (g.region() - 1) * 10,
                    Math.round(materialRate(g.region(), weaponId, attack, harvestPercent) * 1000) / 1000.0,
                    goldPerHour.applyAsLong(g.region())));
        }
        return result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Catalog(int maxOfflineHours, int materialSeconds, double weaknessMaterialBonus, double underpoweredFloor,
                          int stoneBreakSeconds, Intruder intruder, List<Ground> grounds) {
    }

    public record Ground(int region, String nameKo, String weakness, String unlockBossId, String materialId, Chest chest,
                         List<String> enemies) {
    }

    /** 침입자: one roll per windowSeconds of idle at chance; each gives materials of the region material. */
    public record Intruder(int windowSeconds, double chance, int materials) {
    }

    /** 봉인석 상자: materials every break, plus rewards by chance (items or materials). */
    public record Chest(Map<String, Integer> materials, Map<String, Double> chances) {
    }

    /** goldBonusPercent: +10% per region from region 2; materialRate: this sword's material speed there (×). */
    public record GroundStatus(int region, String nameKo, String weakness, String unlockBossId, String materialId,
                               boolean unlocked, boolean selected, long recommendedAttack, int goldBonusPercent,
                               double materialRate,
                               // idle gold of this sword there for an hour (options, codex, facility, economy scale)
                               long goldPerHour) {
    }
}
