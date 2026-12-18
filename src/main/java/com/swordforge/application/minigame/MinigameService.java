package com.swordforge.application.minigame;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.enhance.EnhanceService;
import com.swordforge.application.idle.IdleIncomeService;
import com.swordforge.application.reward.RewardLogService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.domain.minigame.MinigameRecordEntity;
import com.swordforge.domain.minigame.MinigameRecordRepository;
import com.swordforge.domain.minigame.MinigameSessionEntity;
import com.swordforge.domain.minigame.MinigameSessionRepository;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponDefinition;
import com.swordforge.domain.weapon.WeaponInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Minigame sessions (plan/09 5장). The server makes the seed, replays the input log with the game's rules and
 * pays the reward. Client scores are only compared and logged.
 *
 * <ul>
 *   <li>3 rewarded plays per game per day; the day turns at 05:00 KST.</li>
 *   <li>F does not use a play and gives nothing. After the 3rd rewarded play the game is practice (no reward).</li>
 *   <li>Rejected: unknown or someone else's session, finished twice, older than the TTL (180 s), finished sooner
 *       than the game's minimum play time, inputs that go back in time, or inputs longer than the real time since start.</li>
 *   <li>Reward, play count, best score, session and ledgers (`minigame_{id}`) change in one transaction.</li>
 * </ul>
 */
@Service
public class MinigameService {

    private static final Logger log = LoggerFactory.getLogger(MinigameService.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** Real time may lag the input log a little (network, rounding). */
    private static final long INPUT_CLOCK_SLACK_MS = 2_000;
    private static final int MAX_INPUT_ROWS = 6_000;
    private static final int CLIENT_SCORE_TOLERANCE = 5;
    /** plan/04 raid bosses in region order; the weekly boss rotates through them until the raid server exists. */
    static final List<String> RAID_BOSSES = List.of(
            "stonehead", "hwamuk", "seolhui", "jukgeom", "haeryeon", "cheolbu", "seonghon", "mumyeong");

    private final MinigameCatalog catalog;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.idle.HuntingGroundService huntingGroundService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.economy.EconomyScaleService economyScaleService;
    private final MinigameSessionRepository sessionRepository;
    private final MinigameRecordRepository recordRepository;
    private final PlayerSaveService playerSaveService;
    private final WeaponCatalogService weaponCatalogService;
    private final EnhanceCostService enhanceCostService;
    private final EconomyLogService economyLogService;
    private final RewardLogService rewardLogService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    public MinigameService(
            MinigameCatalog catalog,
            MinigameSessionRepository sessionRepository,
            MinigameRecordRepository recordRepository,
            PlayerSaveService playerSaveService,
            WeaponCatalogService weaponCatalogService,
            EnhanceCostService enhanceCostService,
            EconomyLogService economyLogService,
            RewardLogService rewardLogService,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.catalog = catalog;
        this.sessionRepository = sessionRepository;
        this.recordRepository = recordRepository;
        this.playerSaveService = playerSaveService;
        this.weaponCatalogService = weaponCatalogService;
        this.enhanceCostService = enhanceCostService;
        this.economyLogService = economyLogService;
        this.rewardLogService = rewardLogService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------ start

    @Transactional
    public StartResult start(String userId, String gameId) {
        MinigameRules rules = catalog.rules(gameId);
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Instant now = clock.instant();
        long seed = secureRandom.nextLong();
        String sessionId = UUID.randomUUID().toString();
        sessionRepository.save(new MinigameSessionEntity(sessionId, userId, gameId, seed, now));

        int left = rewardsLeft(userId, gameId, dayOf(now));
        return new StartResult(
                sessionId,
                gameId,
                seed,
                now.plusSeconds(catalog.sessionTtlSeconds()),
                rules.plan(seed),
                "parry".equals(gameId) ? weeklyBoss(now) : null,
                "throw".equals(gameId) ? throwSwords(save, seed) : null,
                left,
                catalog.dailyRewards(),
                left <= 0
        );
    }

    /** Today's rewards left and best score per game (for the 대장간 tab dot and the 수련 list). Read only. */
    @Transactional(readOnly = true)
    public List<GameStatus> status(String userId) {
        LocalDate day = dayOf(clock.instant());
        List<GameStatus> out = new ArrayList<>();
        for (String gameId : catalog.gameIds()) {
            var record = recordRepository.findById(MinigameRecordEntity.keyOf(userId, gameId));
            int used = record.map(r -> r.rewardedOn(day)).orElse(0);
            out.add(new GameStatus(gameId, Math.max(0, catalog.dailyRewards() - used), catalog.dailyRewards(),
                    record.map(MinigameRecordEntity::getBestScore).orElse(0)));
        }
        return List.copyOf(out);
    }

    public record GameStatus(String gameId, int rewardsLeft, int dailyRewards, int bestScore) {
    }

    // ------------------------------------------------------------ finish

    @Transactional
    public FinishResult finish(String userId, String gameId, String sessionId, List<List<Double>> rawInputs, Integer clientScore) {
        MinigameRules rules = catalog.rules(gameId);
        MinigameSessionEntity session = sessionRepository.findById(sessionId == null ? "" : sessionId)
                .filter(found -> found.getUserId().equals(userId) && found.getGameId().equals(gameId))
                .orElseThrow(() -> new IllegalArgumentException("unknown minigame session"));
        if (session.getFinishedAt() != null) {
            throw new IllegalArgumentException("minigame session already finished");
        }
        Instant now = clock.instant();
        long elapsedMs = Duration.between(session.getCreatedAt(), now).toMillis();
        if (elapsedMs > catalog.sessionTtlSeconds() * 1000) {
            throw new IllegalArgumentException("minigame session expired");
        }
        if (elapsedMs < Math.round(catalog.minPlaySeconds(gameId) * 1000)) {
            throw new IllegalArgumentException("minigame play too short");
        }
        List<double[]> inputs = readInputs(gameId, rawInputs, elapsedMs);

        MinigameRules.Result result = rules.score(session.getSeed(), inputs);
        int score = result.score();
        String grade = catalog.gradeOf(score);
        boolean mismatch = clientScore != null && Math.abs(clientScore - score) > CLIENT_SCORE_TOLERANCE;
        if (mismatch) {
            log.warn("minigame score mismatch user={} game={} session={} client={} server={}",
                    userId, gameId, sessionId, clientScore, score);
        }

        LocalDate day = dayOf(now);
        MinigameRecordEntity record = recordRepository.findById(MinigameRecordEntity.keyOf(userId, gameId))
                .orElseGet(() -> new MinigameRecordEntity(userId, gameId, day));
        boolean practice = record.rewardedOn(day) >= catalog.dailyRewards();
        boolean failed = "F".equals(grade);
        boolean rewarded = !practice && !failed;
        List<Grant> grants = rewarded ? grant(userId, gameId, sessionId, grade) : List.of();
        if (rewarded || (failed && catalog.failConsumesReward() && !practice)) {
            record.countReward(day);
        }
        boolean newBest = record.offerScore(score);
        recordRepository.save(record);

        Map<String, Object> details = new LinkedHashMap<>(result.details());
        details.put("inputs", inputs.size());
        details.put("elapsedMs", elapsedMs);
        details.put("clientScoreMismatch", mismatch);
        session.finish(now, score, clientScore, grade, practice, rewarded, writeJson(details));
        sessionRepository.save(session);

        return new FinishResult(
                sessionId, gameId, score, grade, clientScore, mismatch, practice, rewarded, grants,
                Math.max(0, catalog.dailyRewards() - record.rewardedOn(day)), record.getBestScore(), newBest,
                result.details()
        );
    }

    private List<double[]> readInputs(String gameId, List<List<Double>> rawInputs, long elapsedMs) {
        List<List<Double>> rows = rawInputs == null ? List.of() : rawInputs;
        if (rows.size() > MAX_INPUT_ROWS) {
            throw new IllegalArgumentException("too many minigame inputs");
        }
        int width = "slash".equals(gameId) ? 4 : 1;
        List<double[]> out = new ArrayList<>(rows.size());
        double last = 0;
        for (List<Double> row : rows) {
            if (row == null || row.size() < width || row.stream().anyMatch(v -> v == null || !Double.isFinite(v))) {
                throw new IllegalArgumentException("bad minigame input row");
            }
            double t = row.get(0);
            if (t < 0 || t < last) {
                throw new IllegalArgumentException("minigame inputs go back in time");
            }
            last = t;
            double[] values = new double[width];
            for (int i = 0; i < width; i++) {
                values[i] = row.get(i);
            }
            out.add(values);
        }
        if (last > elapsedMs + INPUT_CLOCK_SLACK_MS) {
            throw new IllegalArgumentException("minigame inputs are longer than the session");
        }
        return out;
    }

    // ------------------------------------------------------------ rewards

    /** Grants the grade's rewards to the save and writes the ledgers. Chances use a server-only random. */
    private List<Grant> grant(String userId, String gameId, String sessionId, String grade) {
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        WeaponDefinition weapon = weaponCatalogService.findById(save.currentWeaponId());
        long enhanceCost = enhanceCostService.findCost(weapon.id());
        // materials of the player's hunting ground (plan/09 5장)
        int region = huntingGroundService.regionOf(userId);
        Map<String, Long> materials = new LinkedHashMap<>();
        Map<String, Integer> items = new LinkedHashMap<>();
        List<Grant> grants = new ArrayList<>();
        for (MinigameCatalog.RewardSpec spec : catalog.rewards(gameId, grade)) {
            if (spec.chance() < 1.0 && secureRandom.nextDouble() >= spec.chance()) {
                continue;
            }
            switch (spec.type()) {
                case "gold_x_enhance_cost" -> {
                    long gold = economyScaleService.scaleGold((long) Math.floor(enhanceCost * spec.amount()), weapon.id());
                    materials.merge(PlayerSaveService.GOLD_MATERIAL_ID, gold, Long::sum);
                    grants.add(new Grant("material", PlayerSaveService.GOLD_MATERIAL_ID, gold));
                }
                case "material_region", "material_region_upper" -> {
                    String id = com.swordforge.domain.idle.RegionMaterials.of(region + (spec.type().endsWith("_upper") ? 1 : 0));
                    long amount = Math.round(spec.amount());
                    materials.merge(id, amount, Long::sum);
                    grants.add(new Grant("material", id, amount));
                }
                case "protection_ticket_current" -> {
                    String id = EnhanceService.protectionItemIdFor(weapon.grade());
                    int amount = (int) Math.round(spec.amount());
                    items.merge(id, amount, Integer::sum);
                    grants.add(new Grant("special_item", id, amount));
                }
                case "refine_scroll_current" -> {
                    // plan/03 refine scrolls; the item catalog adds them with the new items (서버 작업 4단계)
                    String id = "refine_scroll_" + weapon.grade().code();
                    int amount = (int) Math.round(spec.amount());
                    items.merge(id, amount, Integer::sum);
                    grants.add(new Grant("special_item", id, amount));
                }
                default -> throw new IllegalStateException("unknown minigame reward type: " + spec.type());
            }
        }
        if (grants.isEmpty()) {
            return List.of();
        }
        PlayerSaveData updated = playerSaveService.mutate(userId, current -> {
            Map<String, Integer> nextItems = new LinkedHashMap<>(current.specialItems());
            items.forEach((id, amount) -> nextItems.merge(id, amount, Integer::sum));
            return current.withMaterials(playerSaveService.mergeMaterials(current.materials(), materials))
                    .withSpecialItems(Map.copyOf(nextItems));
        });
        String type = "minigame_" + gameId;
        Map<String, Object> details = Map.of("sessionId", sessionId, "grade", grade, "weaponId", weapon.id());
        if (!materials.isEmpty()) {
            economyLogService.logMaterialDeltas(userId, type, sessionId, materials, updated.materials(), details);
            rewardLogService.logMaterialRewards(userId, type, sessionId, materials);
        }
        if (!items.isEmpty()) {
            economyLogService.logSpecialItemDeltas(userId, type, sessionId, items, updated.specialItems(), details);
            items.forEach((id, amount) -> rewardLogService.logSpecialItemReward(userId, type, sessionId, id, amount));
        }
        return List.copyOf(grants);
    }

    // ------------------------------------------------------------ helpers

    /** The reward day: the date in KST, turning at resetHourKst (05:00). */
    LocalDate dayOf(Instant instant) {
        return instant.atZone(KST).minusHours(catalog.resetHourKst()).toLocalDate();
    }

    private int rewardsLeft(String userId, String gameId, LocalDate day) {
        int used = recordRepository.findById(MinigameRecordEntity.keyOf(userId, gameId))
                .map(record -> record.rewardedOn(day))
                .orElse(0);
        return Math.max(0, catalog.dailyRewards() - used);
    }

    /** This week's raid boss (weeks start Monday 05:00 KST). */
    public String weeklyBoss(Instant now) {
        long mondayWeeks = Math.floorDiv(dayOf(now).toEpochDay() + 3, 7);   // 1970-01-01 was a Thursday
        return RAID_BOSSES.get((int) Math.floorMod(mondayWeeks, RAID_BOSSES.size()));
    }

    /**
     * 검 던지기: stored swords in a random order (repeated when short), the equipped sword last.
     * Only for drawing; the score does not depend on which sword flies.
     */
    private List<String> throwSwords(PlayerSaveData save, long seed) {
        int total = 0;
        for (var stage : catalog.game("throw").path("stages")) {
            total += stage.path("swords").asInt();
        }
        List<String> pool = new ArrayList<>(save.weapons().stream()
                .filter(weapon -> weapon.instanceId() != save.equippedInstanceId())
                .map(WeaponInstance::weaponId)
                .toList());
        SeededRandom random = new SeededRandom(~seed);
        for (int i = pool.size() - 1; i > 0; i--) {
            int j = (int) Math.floor(random.nextDouble() * (i + 1));
            String swap = pool.get(i);
            pool.set(i, pool.get(j));
            pool.set(j, swap);
        }
        String equipped = save.currentWeaponId();
        List<String> out = new ArrayList<>();
        for (int i = 0; out.size() < total - 1; i++) {
            out.add(pool.isEmpty() ? equipped : pool.get(i % pool.size()));
        }
        out.add(equipped);
        return List.copyOf(out);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("failed to serialize minigame details", ex);
        }
    }

    public record StartResult(
            String sessionId,
            String gameId,
            long seed,
            Instant expiresAt,
            // Derived from the seed: what to draw (spawn table, hit times, disk angles, slab opening).
            Map<String, Object> plan,
            // parry: this week's raid boss
            String boss,
            // throw: weapon ids in throwing order, the equipped sword last
            List<String> swords,
            int rewardsLeft,
            int dailyRewards,
            // true when today's rewards are used up: the play is practice
            boolean practice
    ) {
    }

    public record Grant(String kind, String id, long amount) {
    }

    public record FinishResult(
            String sessionId,
            String gameId,
            int score,
            String grade,
            Integer clientScore,
            boolean clientScoreMismatch,
            boolean practice,
            boolean rewarded,
            List<Grant> rewards,
            int rewardsLeft,
            int bestScore,
            boolean newBest,
            Map<String, Object> details
    ) {
    }
}
