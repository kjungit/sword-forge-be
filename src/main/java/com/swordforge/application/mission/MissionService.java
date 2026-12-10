package com.swordforge.application.mission;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.swordforge.application.economy.EconomyLogService;
import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.common.time.GameDay;
import com.swordforge.domain.economy.EconomyTransactionLogRepository;
import com.swordforge.domain.enhance.EnhanceAttemptRepository;
import com.swordforge.domain.minigame.MinigameSessionRepository;
import com.swordforge.domain.mission.AttendanceEntity;
import com.swordforge.domain.mission.AttendanceRepository;
import com.swordforge.domain.mission.MissionClaimEntity;
import com.swordforge.domain.mission.MissionClaimRepository;
import com.swordforge.domain.raid.RaidSessionRepository;
import com.swordforge.domain.save.PlayerSaveData;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 미션·출석. Mission progress is counted from records the game already keeps (enhance attempts, raid and
 * minigame sessions, the economy ledger) since the period start: daily from 05:00 KST, weekly from Monday
 * 05:00 KST. Each reward is taken once per period, plus a bonus when every mission of the period is taken.
 * Attendance pays once per game day along a 7-day cycle (missed days do not reset it).
 * Gold rewards are the equipped sword's enhance cost × goldCostMultiplier, like the minigames.
 */
@Service
public class MissionService {

    public static final String DAILY_ALL = "daily_all";
    public static final String WEEKLY_ALL = "weekly_all";

    private final ObjectMapper objectMapper;
    private final MissionClaimRepository claimRepository;
    private final AttendanceRepository attendanceRepository;
    private final EnhanceAttemptRepository enhanceAttemptRepository;
    private final RaidSessionRepository raidSessionRepository;
    private final MinigameSessionRepository minigameSessionRepository;
    private final EconomyTransactionLogRepository economyRepository;
    private final PlayerSaveService playerSaveService;
    private final EnhanceCostService enhanceCostService;
    private final EconomyLogService economyLogService;
    private final Clock clock;
    private Catalog catalog;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.economy.EconomyScaleService economyScaleService;

    public MissionService(ObjectMapper objectMapper, MissionClaimRepository claimRepository, AttendanceRepository attendanceRepository,
                          EnhanceAttemptRepository enhanceAttemptRepository, RaidSessionRepository raidSessionRepository,
                          MinigameSessionRepository minigameSessionRepository, EconomyTransactionLogRepository economyRepository,
                          PlayerSaveService playerSaveService, EnhanceCostService enhanceCostService,
                          EconomyLogService economyLogService, Clock clock) {
        this.objectMapper = objectMapper;
        this.claimRepository = claimRepository;
        this.attendanceRepository = attendanceRepository;
        this.enhanceAttemptRepository = enhanceAttemptRepository;
        this.raidSessionRepository = raidSessionRepository;
        this.minigameSessionRepository = minigameSessionRepository;
        this.economyRepository = economyRepository;
        this.playerSaveService = playerSaveService;
        this.enhanceCostService = enhanceCostService;
        this.economyLogService = economyLogService;
        this.clock = clock;
    }

    @PostConstruct
    void load() {
        try (InputStream in = new ClassPathResource("data/missions.json").getInputStream()) {
            catalog = objectMapper.readValue(in, Catalog.class);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to load missions", ex);
        }
    }

    // ------------------------------------------------------------ status

    public Status status(String userId) {
        Instant now = clock.instant();
        Instant dayStart = GameDay.start(now);
        Instant weekStart = GameDay.weekStart(now);
        String dayKey = GameDay.of(now, GameDay.RESET_HOUR).toString();
        String weekKey = "w" + GameDay.of(weekStart, GameDay.RESET_HOUR);
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        long cost = enhanceCost(save);
        List<MissionView> daily = views(userId, catalog.daily(), dayStart, dayKey, cost);
        List<MissionView> weekly = views(userId, catalog.weekly(), weekStart, weekKey, cost);
        Bonus dailyAll = bonus(userId, DAILY_ALL, dayKey, daily, catalog.dailyAll(), cost);
        Bonus weeklyAll = bonus(userId, WEEKLY_ALL, weekKey, weekly, catalog.weeklyAll(), cost);
        AttendanceEntity attendance = attendanceRepository.findById(userId).orElseGet(() -> new AttendanceEntity(userId));
        LocalDate today = GameDay.of(now, GameDay.RESET_HOUR);
        boolean claimedToday = today.equals(attendance.getLastDay());
        // the cycle day of today's claim (or of the claim already taken today)
        int cycleDay = ((claimedToday ? attendance.getDays() - 1 : attendance.getDays()) % 7) + 1;
        List<Reward> attendanceRewards = catalog.attendance().stream().map(r -> reward(r, cost)).toList();
        return new Status(daily, dailyAll, weekly, weeklyAll,
                new Attendance(attendance.getDays(), cycleDay, claimedToday, attendanceRewards),
                dayStart.toString(), weekStart.toString());
    }

    private List<MissionView> views(String userId, List<Mission> missions, Instant since, String periodKey, long cost) {
        List<MissionView> result = new ArrayList<>();
        for (Mission m : missions) {
            long progress = progress(userId, m.source(), since);
            boolean claimed = claimRepository.existsById(MissionClaimEntity.keyOf(userId, m.id(), periodKey));
            result.add(new MissionView(m.id(), m.titleKo(), m.source(), Math.min(progress, m.target()), m.target(),
                    progress >= m.target(), claimed, reward(m.reward(), cost)));
        }
        return result;
    }

    private Bonus bonus(String userId, String id, String periodKey, List<MissionView> missions, RewardDef def, long cost) {
        boolean ready = missions.stream().allMatch(MissionView::claimed);
        boolean claimed = claimRepository.existsById(MissionClaimEntity.keyOf(userId, id, periodKey));
        return new Bonus(id, ready, claimed, reward(def, cost));
    }

    long progress(String userId, String source, Instant since) {
        return switch (source) {
            case "enhance_attempts" -> enhanceAttemptRepository.countByUserIdAndCreatedAtGreaterThanEqual(userId, since);
            case "raid_battles" -> raidSessionRepository.countByUserIdAndCreatedAtGreaterThanEqual(userId, since);
            case "minigame_plays" -> minigameSessionRepository.countByUserIdAndCreatedAtGreaterThanEqual(userId, since);
            case "idle_claims" -> economyRepository.countByUserIdAndTransactionTypeAndResourceIdAndCreatedAtGreaterThanEqual(
                    userId, "idle_gold_claim", PlayerSaveService.GOLD_MATERIAL_ID, since);
            case "option_refines" -> economyRepository.countByUserIdAndTransactionTypeAndResourceKindAndCreatedAtGreaterThanEqual(
                    userId, "option_refine", "special_item", since);
            default -> throw new IllegalStateException("unknown mission source: " + source);
        };
    }

    // ------------------------------------------------------------ claims

    /** A mission, or daily_all / weekly_all once every mission of the period is taken. */
    @Transactional
    public Reward claim(String userId, String missionId) {
        Status status = status(userId);
        Instant now = clock.instant();
        String dayKey = GameDay.of(now, GameDay.RESET_HOUR).toString();
        String weekKey = "w" + GameDay.of(GameDay.weekStart(now), GameDay.RESET_HOUR);
        Reward reward;
        String periodKey;
        if (missionId.equals(DAILY_ALL) || missionId.equals(WEEKLY_ALL)) {
            Bonus bonus = missionId.equals(DAILY_ALL) ? status.dailyAll() : status.weeklyAll();
            if (!bonus.ready()) throw new IllegalArgumentException("take every mission reward first");
            if (bonus.claimed()) throw new IllegalArgumentException("mission reward already taken: " + missionId);
            reward = bonus.reward();
            periodKey = missionId.equals(DAILY_ALL) ? dayKey : weekKey;
        } else {
            boolean daily = status.daily().stream().anyMatch(m -> m.id().equals(missionId));
            MissionView view = (daily ? status.daily() : status.weekly()).stream().filter(m -> m.id().equals(missionId)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown mission: " + missionId));
            if (!view.done()) throw new IllegalArgumentException("mission not done yet: " + missionId);
            if (view.claimed()) throw new IllegalArgumentException("mission reward already taken: " + missionId);
            reward = view.reward();
            periodKey = daily ? dayKey : weekKey;
        }
        claimRepository.save(new MissionClaimEntity(userId, missionId, periodKey, now));
        grant(userId, "mission_" + missionId, reward);
        return reward;
    }

    @Transactional
    public Reward attend(String userId) {
        LocalDate today = GameDay.of(clock.instant(), GameDay.RESET_HOUR);
        AttendanceEntity attendance = attendanceRepository.findById(userId).orElseGet(() -> new AttendanceEntity(userId));
        if (today.equals(attendance.getLastDay())) {
            throw new IllegalArgumentException("attendance already taken today");
        }
        long cost = enhanceCost(playerSaveService.getOrCreate(userId));
        Reward reward = reward(catalog.attendance().get(attendance.getDays() % 7), cost);
        attendance.claim(today);
        attendanceRepository.save(attendance);
        grant(userId, "attendance", reward);
        return reward;
    }

    private void grant(String userId, String type, Reward reward) {
        PlayerSaveData updated = playerSaveService.mutate(userId, save -> {
            PlayerSaveData next = save;
            if (reward.gold() > 0) {
                next = next.withMaterials(playerSaveService.mergeMaterials(next.materials(),
                        Map.of(PlayerSaveService.GOLD_MATERIAL_ID, reward.gold())));
            }
            if (!reward.items().isEmpty()) {
                Map<String, Integer> items = new LinkedHashMap<>(next.specialItems());
                reward.items().forEach((k, v) -> items.merge(k, v, Integer::sum));
                next = next.withSpecialItems(Map.copyOf(items));
            }
            return next;
        });
        if (reward.gold() > 0) {
            economyLogService.logMaterialDeltas(userId, type, type, Map.of(PlayerSaveService.GOLD_MATERIAL_ID, reward.gold()),
                    updated.materials(), Map.of());
        }
        if (!reward.items().isEmpty()) {
            economyLogService.logSpecialItemDeltas(userId, type, type, reward.items(), updated.specialItems(), Map.of());
        }
    }

    /** The equipped sword's enhance cost × its economy scale: the gold unit of mission rewards. */
    private long enhanceCost(PlayerSaveData save) {
        try {
            return economyScaleService.scaleGold(enhanceCostService.findCost(save.currentWeaponId()), save.currentWeaponId());
        } catch (IllegalArgumentException ex) {
            return 0L;
        }
    }

    private static Reward reward(RewardDef def, long cost) {
        return new Reward((long) Math.floor(cost * def.goldCostMultiplier()), def.items());
    }

    // ------------------------------------------------------------ records

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Catalog(List<Mission> daily, RewardDef dailyAll, List<Mission> weekly, RewardDef weeklyAll,
                          List<RewardDef> attendance) {
    }

    public record Mission(String id, String titleKo, String source, int target, RewardDef reward) {
    }

    public record RewardDef(double goldCostMultiplier, Map<String, Integer> items) {
    }

    public record Reward(long gold, Map<String, Integer> items) {
    }

    public record MissionView(String id, String titleKo, String source, long progress, int target, boolean done,
                              boolean claimed, Reward reward) {
    }

    public record Bonus(String id, boolean ready, boolean claimed, Reward reward) {
    }

    /** cycleDay: today's day in the 7-day cycle (1..7); rewards: the 7 days for the current sword. */
    public record Attendance(int days, int cycleDay, boolean claimedToday, List<Reward> rewards) {
    }

    public record Status(List<MissionView> daily, Bonus dailyAll, List<MissionView> weekly, Bonus weeklyAll,
                         Attendance attendance, String dayStart, String weekStart) {
    }
}
