package com.swordforge.application.raid;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.codex.CodexService;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.form.FormService;
import com.swordforge.application.item.SpecialItemCatalogService;
import com.swordforge.application.minigame.MinigameService;
import com.swordforge.application.option.OptionCatalogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.common.time.GameDay;
import com.swordforge.domain.raid.RaidCatalog;
import com.swordforge.domain.raid.RaidEntryEntity;
import com.swordforge.domain.raid.RaidEntryRepository;
import com.swordforge.domain.raid.RaidRecordEntity;
import com.swordforge.domain.raid.RaidRecordRepository;
import com.swordforge.domain.raid.RaidSessionEntity;
import com.swordforge.domain.raid.RaidSessionRepository;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 레이드 (plan/04). Bosses 1..8 unlock in order (stage 1 of the previous boss). 3 entries a day across bosses
 * (05:00 KST), a sweep uses one too. The server computes every hit from the equipped sword (attack, options,
 * form and codex raid bonus, weakness); {@code start} returns the hit log without taps for the client to play,
 * {@code finish} takes the weak point tap times, recomputes and pays: damage chests (5 per boss killed + 1~5 by
 * the last stage's damage, max 15), first clears (stage 1 special, every 5th a big reward, otherwise gold),
 * ×2 for the weekly boss.
 */
@Service
public class RaidService {

    private final ObjectMapper objectMapper;
    private final RaidSessionRepository sessionRepository;
    private final RaidRecordRepository recordRepository;
    private final RaidEntryRepository entryRepository;
    private final PlayerSaveService playerSaveService;
    private final WeaponCatalogService weaponCatalogService;
    private final OptionCatalogService optionCatalogService;
    private final FormService formService;
    private final CodexService codexService;
    private final EnhanceCostService enhanceCostService;
    private final SpecialItemCatalogService specialItemCatalogService;
    private final MinigameService minigameService;
    private final EconomyLogService economyLogService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private RaidCatalog catalog;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.economy.EconomyScaleService economyScaleService;

    public RaidService(ObjectMapper objectMapper, RaidSessionRepository sessionRepository, RaidRecordRepository recordRepository,
                       RaidEntryRepository entryRepository, PlayerSaveService playerSaveService,
                       WeaponCatalogService weaponCatalogService, OptionCatalogService optionCatalogService,
                       FormService formService, CodexService codexService, EnhanceCostService enhanceCostService,
                       SpecialItemCatalogService specialItemCatalogService, MinigameService minigameService,
                       EconomyLogService economyLogService, Clock clock) {
        this.objectMapper = objectMapper;
        this.sessionRepository = sessionRepository;
        this.recordRepository = recordRepository;
        this.entryRepository = entryRepository;
        this.playerSaveService = playerSaveService;
        this.weaponCatalogService = weaponCatalogService;
        this.optionCatalogService = optionCatalogService;
        this.formService = formService;
        this.codexService = codexService;
        this.enhanceCostService = enhanceCostService;
        this.specialItemCatalogService = specialItemCatalogService;
        this.minigameService = minigameService;
        this.economyLogService = economyLogService;
        this.clock = clock;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/raids.json").getInputStream()) {
            catalog = objectMapper.readValue(in, RaidCatalog.class);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load raids", ex);
        }
    }

    public RaidCatalog catalog() {
        return catalog;
    }

    /** How many swords the status offers for each phase of a phased boss. */
    private static final int PHASE_CANDIDATES = 6;

    // ------------------------------------------------------------ status

    public RaidStatus status(String userId) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        String weekly = minigameService.weeklyBoss(clock.instant());
        double codexBonus = codexService.bonuses(userId).raidAttackPercent();
        Stats stats = stats(save.require(save.equippedInstanceId()), codexBonus);
        List<BossStatus> bosses = new ArrayList<>();
        for (int i = 0; i < catalog.bosses().size(); i++) {
            RaidCatalog.Boss boss = catalog.bosses().get(i);
            RaidRecordEntity record = record(userId, boss.id());
            int next = record.getHighestCleared() + 1;
            double[] perPhase = damagePerPhase(boss, lineup(boss, stats));
            bosses.add(new BossStatus(boss.id(), boss.nameKo(), boss.titleKo(), boss.region(), boss.weakness(),
                    boss.phases() == null ? List.of() : boss.phases(), unlocked(userId, i), record.getHighestCleared(), next,
                    RaidRules.stageHp(stageOneHp(boss), catalog.stageHpGrowth(), next), record.getBestStage(),
                    record.getBestChests(), boss.id().equals(weekly), (long) Math.floor(perPhase[0]),
                    phaseCandidates(boss, save, codexBonus)));
        }
        Instant now = clock.instant();
        long resetIn = Duration.between(now, GameDay.start(now).plus(Duration.ofDays(1))).toSeconds();
        return new RaidStatus(bosses, entriesLeft(userId), catalog.dailyEntries(), weekly, resetIn);
    }

    /** Highest stage cleared of a boss (hunting grounds open on stage 1 of their region's boss). */
    public int highestCleared(String userId, String bossId) {
        return record(userId, bossId).getHighestCleared();
    }

    public int entriesLeft(String userId) {
        LocalDate day = today();
        int used = entryRepository.findById(userId).map(e -> e.usedOn(day)).orElse(0);
        return Math.max(0, catalog.dailyEntries() - used);
    }

    // ------------------------------------------------------------ battle

    @Transactional
    public Start start(String userId, String bossId) {
        return start(userId, bossId, null);
    }

    /**
     * {@code phaseSwords}: for a boss with phases (무명), the sword instance for each phase; null or 0 in a place
     * means the equipped sword. Other bosses do not take a line-up.
     */
    @Transactional
    public Start start(String userId, String bossId, List<Long> phaseSwords) {
        int index = indexOf(bossId);
        RaidCatalog.Boss boss = catalog.bosses().get(index);
        if (!unlocked(userId, index)) {
            throw new IllegalArgumentException("raid boss is locked: " + bossId);
        }
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        double codexBonus = codexService.bonuses(userId).raidAttackPercent();
        Stats equipped = stats(save.require(save.equippedInstanceId()), codexBonus);
        List<Stats> lineup = lineup(boss, equipped);
        if (phaseSwords != null && !phaseSwords.isEmpty()) {
            if (boss.phases() == null || boss.phases().isEmpty()) {
                throw new IllegalArgumentException("raid boss has no phases: " + bossId);
            }
            if (phaseSwords.size() != boss.phases().size()) {
                throw new IllegalArgumentException("phaseSwords needs " + boss.phases().size() + " swords");
            }
            lineup = new ArrayList<>();
            for (Long instanceId : phaseSwords) {
                lineup.add(instanceId == null || instanceId == 0L ? equipped : stats(save.require(instanceId), codexBonus));
            }
        }
        useEntry(userId);
        // rewards follow the most advanced sword in the line-up (the smallest economy scale)
        Stats stats = lineup.stream().min(java.util.Comparator.comparingDouble(s -> economyScaleService.scale(s.weaponId())))
                .orElse(equipped);
        int startStage = record(userId, bossId).getHighestCleared() + 1;
        RaidSessionEntity session = new RaidSessionEntity(userId, bossId, random.nextLong(), startStage, clock.instant());
        RaidRules.Params params = params(boss, lineup, startStage);
        session.setDetailsJson(write(Map.of("stats", stats, "lineup", lineup)));
        sessionRepository.save(session);
        RaidRules.Outcome preview = RaidRules.run(params, session.getSeed(), Set.of());
        List<Long> weakTimes = RaidRules.weakTicks(params).stream().map(t -> RaidRules.tickTime(params, t)).toList();
        // HP of the stages this battle can reach (at most one kill per hit), for the client's HP bar
        List<Long> stageHps = new ArrayList<>();
        for (int s = startStage; s < startStage + catalog.battleSeconds() * catalog.hitsPerSecond() + 1; s++) {
            stageHps.add(RaidRules.stageHp(stageOneHp(boss), catalog.stageHpGrowth(), s));
        }
        return new Start(session.getSessionId(), bossId, startStage, stageHps.get(0), stageHps,
                catalog.battleSeconds() * 1000L, weakTimes, catalog.weakPointWindowMs(), preview.hits(),
                stats.weaponId(), entriesLeft(userId), phaseSwordViews(boss, lineup));
    }

    @Transactional
    public Finish finish(String userId, String sessionId, List<Long> taps) {
        RaidSessionEntity session = sessionRepository.findById(sessionId)
                .filter(s -> s.getUserId().equals(userId))
                .orElseThrow(() -> new IllegalArgumentException("unknown raid session: " + sessionId));
        if (session.getFinishedAt() != null) {
            throw new IllegalArgumentException("raid session already finished");
        }
        Instant now = clock.instant();
        if (Duration.between(session.getCreatedAt(), now).toMinutes() >= catalog.sessionMinutes()) {
            throw new IllegalArgumentException("raid session expired");
        }
        RaidCatalog.Boss boss = catalog.bosses().get(indexOf(session.getBossId()));
        Stats stats = readStats(session);
        List<Stats> lineup = readLineup(session, boss, stats);
        RaidRules.Params params = params(boss, lineup, session.getStartStage());
        // taps later than real time (+2 s) are ignored; one per weak point window
        long elapsed = Duration.between(session.getCreatedAt(), now).toMillis() + 2000;
        Set<Integer> tapped = new HashSet<>();
        for (Integer tick : RaidRules.weakTicks(params)) {
            long at = RaidRules.tickTime(params, tick);
            for (Long tap : taps == null ? List.<Long>of() : taps) {
                if (tap != null && tap <= elapsed && tap <= at && tap >= at - catalog.weakPointWindowMs()) {
                    tapped.add(tick);
                    break;
                }
            }
        }
        RaidRules.Outcome outcome = RaidRules.run(params, session.getSeed(), tapped);
        int chests = chestsFor(outcome);
        boolean weekly = boss.id().equals(minigameService.weeklyBoss(now));
        int multiplier = weekly ? catalog.weeklyMultiplier() : 1;

        Reward reward = chestReward(boss, outcome.finalStage(), chests, multiplier, stats.weaponId());
        RaidRecordEntity record = record(userId, boss.id());
        Reward firstClear = Reward.EMPTY;
        List<Integer> firstCleared = new ArrayList<>();
        for (int stage : outcome.cleared()) {
            if (stage > record.getHighestCleared()) {
                firstCleared.add(stage);
                firstClear = firstClear.plus(firstClearReward(boss, stage, stats.weaponId()));
            }
        }
        if (!outcome.cleared().isEmpty()) {
            record.setHighestCleared(Math.max(record.getHighestCleared(), outcome.cleared().get(outcome.cleared().size() - 1)));
        }
        record.offerBest(outcome.finalStage(), chests);
        recordRepository.save(record);
        Reward total = reward.plus(firstClear);
        PlayerSaveData updated = grant(userId, "raid_" + boss.id(), sessionId, total);
        session.setFinishedAt(now);
        session.setDetailsJson(write(Map.of("stats", stats, "lineup", lineup, "tapped", tapped, "chests", chests, "cleared", outcome.cleared(),
                "finalStage", outcome.finalStage(), "totalDamage", outcome.totalDamage())));
        sessionRepository.save(session);
        return new Finish(sessionId, boss.id(), outcome.hits(), outcome.cleared(), firstCleared, outcome.finalStage(),
                outcome.finalDealt(), outcome.finalHp(), outcome.totalDamage(), outcome.tappedWeakPoints(), chests, weekly,
                reward, firstClear, record.getHighestCleared(), playerSaveService.goldOf(updated.materials()), entriesLeft(userId));
    }

    /** 소탕: the best run's chests again (no first clears), using an entry. */
    @Transactional
    public Sweep sweep(String userId, String bossId) {
        RaidCatalog.Boss boss = catalog.bosses().get(indexOf(bossId));
        RaidRecordEntity record = record(userId, bossId);
        if (record.getBestStage() <= 0 || record.getBestChests() <= 0) {
            throw new IllegalArgumentException("no raid record to sweep: " + bossId);
        }
        useEntry(userId);
        boolean weekly = boss.id().equals(minigameService.weeklyBoss(clock.instant()));
        PlayerSaveData sweeper = playerSaveService.getOrCreate(userId);
        Reward reward = chestReward(boss, record.getBestStage(), record.getBestChests(), weekly ? catalog.weeklyMultiplier() : 1,
                sweeper.currentWeaponId());
        PlayerSaveData updated = grant(userId, "raid_sweep_" + boss.id(), bossId, reward);
        return new Sweep(bossId, record.getBestStage(), record.getBestChests(), weekly, reward,
                playerSaveService.goldOf(updated.materials()), entriesLeft(userId));
    }

    // ------------------------------------------------------------ numbers

    /** The sword's raid numbers at the moment of starting (kept with the session). */
    Stats stats(String userId, PlayerSaveData save) {
        return stats(save.require(save.equippedInstanceId()), codexService.bonuses(userId).raidAttackPercent());
    }

    private Stats stats(WeaponInstance sword, double codexRaidAttackPercent) {
        WeaponDefinition weapon = weaponCatalogService.findById(sword.weaponId());
        String form = sword.form();
        double keen = optionCatalogService.total(weapon.id(), form, sword.options(), "attack_percent");
        double insight = optionCatalogService.total(weapon.id(), form, sword.options(), "crit_chance_points");
        double lethal = optionCatalogService.total(weapon.id(), form, sword.options(), "crit_damage_percent");
        double sealbreak = optionCatalogService.total(weapon.id(), form, sword.options(), "boss_damage_percent");
        double resonance = optionCatalogService.total(weapon.id(), form, sword.options(), "weakness_damage_percent");
        double raidBonus = formService.form(form).raidAttackPercent() + codexRaidAttackPercent;
        double attack = weapon.attackPower() * (1 + keen / 100.0) * (1 + raidBonus / 100.0) * (1 + sealbreak / 100.0);
        return new Stats(weapon.id(), WeaponIds.lineageOf(weapon.id()), attack,
                Math.min(1.0, catalog.critChance() + insight / 100.0), catalog.critDamage() + lethal / 100.0, resonance,
                sword.instanceId(), form);
    }

    /** The weakness of each phase; bosses without phases have one. */
    private static List<String> phasesOf(RaidCatalog.Boss boss) {
        return boss.phases() != null && !boss.phases().isEmpty()
                ? boss.phases()
                : java.util.Collections.singletonList(boss.weakness());
    }

    /** One sword for every phase. */
    private static List<Stats> lineup(RaidCatalog.Boss boss, Stats stats) {
        return java.util.Collections.nCopies(phasesOf(boss).size(), stats);
    }

    private double phaseDamage(String weakness, Stats stats) {
        boolean weak = weakness != null && weakness.equals(stats.lineage());
        return stats.attack() * (weak ? 1 + catalog.weaknessBonus() + stats.resonancePercent() / 100.0 : 1.0);
    }

    private double[] damagePerPhase(RaidCatalog.Boss boss, List<Stats> lineup) {
        List<String> phases = phasesOf(boss);
        double[] result = new double[phases.size()];
        for (int i = 0; i < phases.size(); i++) {
            result[i] = phaseDamage(phases.get(i), lineup.get(i));
        }
        return result;
    }

    private RaidRules.Params params(RaidCatalog.Boss boss, List<Stats> lineup, int startStage) {
        return new RaidRules.Params(startStage, stageOneHp(boss), catalog.stageHpGrowth(), catalog.battleSeconds(),
                catalog.hitsPerSecond(), catalog.weakPointEverySeconds(),
                lineup.stream().mapToDouble(Stats::critChance).toArray(),
                lineup.stream().mapToDouble(Stats::critDamage).toArray(),
                damagePerPhase(boss, lineup));
    }

    private List<PhaseSword> phaseSwordViews(RaidCatalog.Boss boss, List<Stats> lineup) {
        List<String> phases = phasesOf(boss);
        List<PhaseSword> result = new ArrayList<>();
        for (int i = 0; i < phases.size(); i++) {
            Stats s = lineup.get(i);
            result.add(phaseSword(phases.get(i), s));
        }
        return result;
    }

    private PhaseSword phaseSword(String weakness, Stats s) {
        return new PhaseSword(weakness, s.instanceId(), s.weaponId(), weaponCatalogService.findById(s.weaponId()).nameKo(),
                s.form(), (long) Math.floor(phaseDamage(weakness, s)), weakness != null && weakness.equals(s.lineage()));
    }

    /**
     * For a boss with phases: the player's strongest swords for each phase (hit before crits), best first.
     * The client offers these when lining up; empty for other bosses.
     */
    private List<List<PhaseSword>> phaseCandidates(RaidCatalog.Boss boss, PlayerSaveData save, double codexBonus) {
        if (boss.phases() == null || boss.phases().isEmpty()) {
            return List.of();
        }
        List<Stats> all = save.weapons().stream().map(w -> stats(w, codexBonus)).toList();
        List<List<PhaseSword>> result = new ArrayList<>();
        for (String weakness : boss.phases()) {
            result.add(all.stream()
                    .sorted(java.util.Comparator.comparingDouble((Stats s) -> -phaseDamage(weakness, s))
                            .thenComparingLong(Stats::instanceId))
                    .limit(PHASE_CANDIDATES)
                    .map(s -> phaseSword(weakness, s))
                    .toList());
        }
        return result;
    }

    public double stageOneHp(RaidCatalog.Boss boss) {
        return weaponCatalogService.findById(WeaponIds.of(WeaponIds.DEFAULT_LINEAGE, boss.refSlot())).attackPower()
                * (double) catalog.hpPerRefAttack();
    }

    int chestsFor(RaidRules.Outcome outcome) {
        int chests = catalog.chestsPerKill() * outcome.cleared().size();
        double fraction = outcome.finalHp() <= 0 ? 0 : (double) outcome.finalDealt() / outcome.finalHp();
        for (double threshold : catalog.chestThresholds()) {
            if (fraction >= threshold) chests++;
        }
        return Math.min(catalog.maxChests(), chests);
    }

    private double scale(int stage) {
        return 1 + catalog.chestStageScale() * (stage - 1);
    }

    /** Chest gold: the boss's reference sword cost × multiplier × stage, at the player's sword's economy scale. */
    private long chestGold(RaidCatalog.Boss boss, int stage, String weaponId) {
        String ref = WeaponIds.of(WeaponIds.DEFAULT_LINEAGE, boss.refSlot());
        long cost = enhanceCostService.findCost(ref);
        return economyScaleService.scaleGold((long) Math.floor(cost * boss.chest().goldCostMultiplier() * scale(stage)), weaponId);
    }

    Reward chestReward(RaidCatalog.Boss boss, int stage, int chests, int multiplier, String weaponId) {
        if (chests <= 0) {
            return Reward.EMPTY;
        }
        Map<String, Long> materials = new LinkedHashMap<>();
        materials.put(PlayerSaveService.GOLD_MATERIAL_ID, chestGold(boss, stage, weaponId) * chests * multiplier);
        boss.chest().materials().forEach((id, amount) ->
                materials.merge(id, Math.round(amount * scale(stage)) * chests * multiplier, Long::sum));
        Map<String, Integer> items = new LinkedHashMap<>();
        for (int c = 0; c < chests; c++) {
            for (Map.Entry<String, Double> chance : boss.chest().itemChances().entrySet()) {
                if (random.nextDouble() < chance.getValue()) {
                    items.merge(chance.getKey(), multiplier, Integer::sum);
                }
            }
        }
        return split(materials, items);
    }

    private Reward firstClearReward(RaidCatalog.Boss boss, int stage, String weaponId) {
        if (stage == 1) {
            return split(Map.of(), boss.firstClearRewards().items());
        }
        if (stage % catalog.milestoneEvery() == 0) {
            return split(Map.of(), boss.milestoneRewards().items());
        }
        return new Reward(Map.of(PlayerSaveService.GOLD_MATERIAL_ID,
                (long) Math.floor(chestGold(boss, stage, weaponId) * catalog.plainFirstClearChestGold())), Map.of());
    }

    /** Item ids that are materials (진화 고정석, 흑옥 심장) go to materials. */
    private Reward split(Map<String, Long> materials, Map<String, Integer> items) {
        Map<String, Long> m = new LinkedHashMap<>(materials);
        Map<String, Integer> i = new LinkedHashMap<>();
        items.forEach((id, amount) -> {
            if (isItem(id)) i.merge(id, amount, Integer::sum);
            else m.merge(id, (long) amount, Long::sum);
        });
        return new Reward(m, i);
    }

    private boolean isItem(String id) {
        try {
            specialItemCatalogService.findById(id);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private PlayerSaveData grant(String userId, String type, String reference, Reward reward) {
        Map<String, Long> materials = new LinkedHashMap<>();
        reward.materials().forEach((k, v) -> { if (v > 0) materials.put(k, v); });
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            PlayerSaveData next = save.withMaterials(playerSaveService.mergeMaterials(save.materials(), materials));
            if (!reward.items().isEmpty()) {
                Map<String, Integer> items = new LinkedHashMap<>(next.specialItems());
                reward.items().forEach((k, v) -> items.merge(k, v, Integer::sum));
                next = next.withSpecialItems(Map.copyOf(items));
            }
            return next;
        });
        if (!materials.isEmpty()) {
            economyLogService.logMaterialDeltas(userId, type, reference, materials, updated.materials(), Map.of("session", reference));
        }
        if (!reward.items().isEmpty()) {
            economyLogService.logSpecialItemDeltas(userId, type, reference, reward.items(), updated.specialItems(), Map.of("session", reference));
        }
        return updated;
    }

    // ------------------------------------------------------------ helpers

    private boolean unlocked(String userId, int index) {
        return index == 0 || record(userId, catalog.bosses().get(index - 1).id()).getHighestCleared() >= 1;
    }

    private int indexOf(String bossId) {
        for (int i = 0; i < catalog.bosses().size(); i++) {
            if (catalog.bosses().get(i).id().equals(bossId)) return i;
        }
        throw new IllegalArgumentException("unknown raid boss: " + bossId);
    }

    private RaidRecordEntity record(String userId, String bossId) {
        return recordRepository.findById(RaidRecordEntity.keyOf(userId, bossId)).orElseGet(() -> new RaidRecordEntity(userId, bossId));
    }

    private void useEntry(String userId) {
        LocalDate day = today();
        RaidEntryEntity entry = entryRepository.findById(userId).orElseGet(() -> new RaidEntryEntity(userId, day));
        if (entry.usedOn(day) >= catalog.dailyEntries()) {
            throw new IllegalArgumentException("no raid entries left today");
        }
        entry.use(day);
        entryRepository.save(entry);
    }

    private LocalDate today() {
        return GameDay.of(clock.instant(), GameDay.RESET_HOUR);
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Stats readStats(RaidSessionEntity session) {
        try {
            return objectMapper.treeToValue(objectMapper.readTree(session.getDetailsJson()).get("stats"), Stats.class);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** The line-up kept at start; sessions from before line-ups fight with one sword. */
    private List<Stats> readLineup(RaidSessionEntity session, RaidCatalog.Boss boss, Stats fallback) {
        try {
            var node = objectMapper.readTree(session.getDetailsJson()).get("lineup");
            if (node == null || !node.isArray() || node.size() != phasesOf(boss).size()) {
                return lineup(boss, fallback);
            }
            List<Stats> result = new ArrayList<>();
            for (var one : node) {
                result.add(objectMapper.treeToValue(one, Stats.class));
            }
            return result;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // ------------------------------------------------------------ records

    public record Stats(String weaponId, String lineage, double attack, double critChance, double critDamage,
                        double resonancePercent, long instanceId, String form) {
    }

    /** A sword in a phase: weakness is the phase's weak lineage, hitDamage the hit before crits, weak whether it hits the weakness. */
    public record PhaseSword(String weakness, long instanceId, String weaponId, String nameKo, String form,
                             long hitDamage, boolean weak) {
    }

    public record Reward(Map<String, Long> materials, Map<String, Integer> items) {
        static final Reward EMPTY = new Reward(Map.of(), Map.of());

        Reward plus(Reward other) {
            Map<String, Long> m = new LinkedHashMap<>(materials);
            other.materials().forEach((k, v) -> m.merge(k, v, Long::sum));
            Map<String, Integer> i = new LinkedHashMap<>(items);
            other.items().forEach((k, v) -> i.merge(k, v, Integer::sum));
            return new Reward(m, i);
        }
    }

    public record BossStatus(String id, String nameKo, String titleKo, int region, String weakness, List<String> phases,
                             boolean unlocked, int highestCleared, int nextStage, long nextStageHp, int bestStage,
                             int bestChests, boolean weekly, long hitDamage, List<List<PhaseSword>> phaseCandidates) {
    }

    /** entriesResetInSeconds: seconds until the daily entries come back (05:00 KST). */
    public record RaidStatus(List<BossStatus> bosses, int entriesLeft, int dailyEntries, String weeklyBoss,
                             long entriesResetInSeconds) {
    }

    public record Start(String sessionId, String bossId, int startStage, long stageHp, List<Long> stageHps, long battleMs,
                        List<Long> weakPointTimes,
                        int weakPointWindowMs, List<RaidRules.Hit> hits, String weaponId, int entriesLeft,
                        List<PhaseSword> phaseSwords) {
    }

    public record Finish(String sessionId, String bossId, List<RaidRules.Hit> hits, List<Integer> cleared,
                         List<Integer> firstCleared, int finalStage, long finalDealt, long finalHp, long totalDamage,
                         int tappedWeakPoints, int chests, boolean weekly, Reward chestReward, Reward firstClearReward,
                         int highestCleared, long totalGold, int entriesLeft) {
    }

    public record Sweep(String bossId, int stage, int chests, boolean weekly, Reward reward, long totalGold, int entriesLeft) {
    }
}
