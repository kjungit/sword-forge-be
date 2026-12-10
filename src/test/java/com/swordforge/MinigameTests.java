package com.swordforge;

import com.swordforge.application.enhance.EnhanceCostService;
import com.swordforge.application.minigame.MinigameCatalog;
import com.swordforge.application.minigame.MinigameRules;
import com.swordforge.application.minigame.MinigameService;
import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.economy.EconomyTransactionLogEntity;
import com.swordforge.domain.economy.EconomyTransactionLogRepository;
import com.swordforge.domain.save.PlayerSaveData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** plan/09 5장: seed + input replay, rejections, daily rewards and practice. */
@SpringBootTest
@Import(MinigameTests.Clocks.class)
class MinigameTests {

    /** A clock the tests move by hand. */
    static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock(Instant.parse("2026-12-01T03:00:00Z"));   // 12:00 KST
        }
    }

    @Autowired
    private MovableClock clock;

    @Autowired
    private MinigameService minigameService;

    @Autowired
    private MinigameCatalog catalog;

    @Autowired
    private PlayerSaveService playerSaveService;

    @Autowired
    private EnhanceCostService enhanceCostService;

    @Autowired
    private EconomyTransactionLogRepository economyTransactionLogRepository;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.parse("2026-12-01T03:00:00Z"));
    }

    // ------------------------------------------------------------ determinism

    @Test
    void sameSeedAndSameInputsGiveTheSameScore() {
        long seed = 0x5EED_1234_ABCDL;
        for (String gameId : List.of("slash", "parry", "throw", "stack")) {
            MinigameRules rules = catalog.rules(gameId);
            List<double[]> inputs = inputsFor(gameId, rules.plan(seed));
            MinigameRules.Result first = rules.score(seed, inputs);
            MinigameRules.Result second = rules.score(seed, copy(inputs));
            Assertions.assertEquals(first.score(), second.score(), gameId);
            Assertions.assertEquals(first.details(), second.details(), gameId);
            Assertions.assertEquals(rules.plan(seed), rules.plan(seed), gameId + " plan");
        }
        // the plan really depends on the seed
        Assertions.assertNotEquals(catalog.rules("slash").plan(1L), catalog.rules("slash").plan(2L));
    }

    @Test
    void perfectInputsScoreFullMarks() {
        long seed = 42L;
        MinigameRules parry = catalog.rules("parry");
        Assertions.assertEquals(100, parry.score(seed, inputsFor("parry", parry.plan(seed))).score());
        MinigameRules stack = catalog.rules("stack");
        Assertions.assertEquals(100, stack.score(seed, inputsFor("stack", stack.plan(seed))).score());
        // no input at all: parry loses every heart, stack never drops a slab
        Assertions.assertEquals(0, parry.score(seed, List.of()).score());
        Assertions.assertEquals(0, stack.score(seed, List.of()).score());
    }

    @Test
    void serverRescoresTheSessionSeedAndIgnoresTheClientScore() {
        String userId = "mg-rescore";
        newSave(userId);
        MinigameService.StartResult start = minigameService.start(userId, "slash");
        List<double[]> inputs = inputsFor("slash", start.plan());
        int expected = catalog.rules("slash").score(start.seed(), inputs).score();
        clock.advance(Duration.ofSeconds(26));

        MinigameService.FinishResult result = minigameService.finish(userId, "slash", start.sessionId(), rows(inputs), 100);

        Assertions.assertEquals(expected, result.score());
        Assertions.assertEquals(expected < 95, result.clientScoreMismatch());
    }

    // ------------------------------------------------------------ rejections

    @Test
    void tooShortPlayIsRejectedAndChangesNothing() {
        String userId = "mg-short";
        newSave(userId);
        long goldBefore = gold(userId);
        MinigameService.StartResult start = minigameService.start(userId, "parry");
        List<double[]> perfect = inputsFor("parry", start.plan());
        clock.advance(Duration.ofMillis(2_500));                  // parry needs 3 s

        IllegalArgumentException ex = Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish(userId, "parry", start.sessionId(), rows(perfect.subList(0, 1)), null));
        Assertions.assertTrue(ex.getMessage().contains("too short"));
        Assertions.assertEquals(goldBefore, gold(userId));
        Assertions.assertEquals(3, minigameService.start(userId, "parry").rewardsLeft());
    }

    @Test
    void sessionIsRejectedWhenReusedExpiredBackwardsOrFaster() {
        String userId = "mg-reject";
        newSave(userId);
        MinigameService.StartResult start = minigameService.start(userId, "stack");
        clock.advance(Duration.ofSeconds(5));
        // inputs going back in time
        IllegalArgumentException backwards = Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish(userId, "stack", start.sessionId(), List.of(List.of(900.0), List.of(800.0)), null));
        Assertions.assertTrue(backwards.getMessage().contains("back in time"));
        // an input log longer than the real time since start (5 s + slack)
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish(userId, "stack", start.sessionId(), List.of(List.of(20_000.0)), null));
        // someone else's session
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish("someone-else", "stack", start.sessionId(), List.of(), null));

        minigameService.finish(userId, "stack", start.sessionId(), List.of(List.of(1_000.0)), null);
        IllegalArgumentException twice = Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish(userId, "stack", start.sessionId(), List.of(), null));
        Assertions.assertTrue(twice.getMessage().contains("already finished"));

        MinigameService.StartResult late = minigameService.start(userId, "stack");
        clock.advance(Duration.ofSeconds(181));
        IllegalArgumentException expired = Assertions.assertThrows(IllegalArgumentException.class,
                () -> minigameService.finish(userId, "stack", late.sessionId(), List.of(), null));
        Assertions.assertTrue(expired.getMessage().contains("expired"));
    }

    // ------------------------------------------------------------ rewards and daily count

    @Test
    void fourthPlayOfTheDayIsPracticeAndRewardsAreLogged() {
        String userId = "mg-practice";
        newSave(userId);
        long cost = enhanceCostService.findCost("jade_normal_02");   // the equipped sword
        for (int play = 1; play <= 3; play++) {
            MinigameService.FinishResult result = playParryPerfectly(userId);
            Assertions.assertEquals("S", result.grade());
            Assertions.assertTrue(result.rewarded());
            Assertions.assertFalse(result.practice());
            Assertions.assertEquals(3 - play, result.rewardsLeft());
        }
        // S: current-grade protection ticket + gold x1 enhance cost, three times
        PlayerSaveData save = playerSaveService.getOrCreate(userId);
        Assertions.assertEquals(3, save.specialItems().get("basic_protection_ticket"));
        Assertions.assertEquals(PlayerSaveService.DEFAULT_STARTING_GOLD + 3 * cost, gold(userId));
        List<EconomyTransactionLogEntity> logs = economyTransactionLogRepository.findAll().stream()
                .filter(log -> log.getUserId().equals(userId) && log.getTransactionType().equals("minigame_parry"))
                .toList();
        Assertions.assertEquals(6, logs.size());   // gold + ticket per play
        Assertions.assertTrue(logs.stream().anyMatch(log -> log.getResourceId().equals("gold") && log.getAmount() == cost));

        MinigameService.GameStatus parryStatus = minigameService.status(userId).stream()
                .filter(s -> s.gameId().equals("parry")).findFirst().orElseThrow();
        Assertions.assertEquals(0, parryStatus.rewardsLeft());
        Assertions.assertEquals(100, parryStatus.bestScore());
        Assertions.assertTrue(minigameService.status(userId).stream()
                .filter(s -> !s.gameId().equals("parry")).allMatch(s -> s.rewardsLeft() == 3));
        Assertions.assertTrue(minigameService.start(userId, "parry").practice());
        MinigameService.FinishResult fourth = playParryPerfectly(userId);
        Assertions.assertTrue(fourth.practice());
        Assertions.assertFalse(fourth.rewarded());
        Assertions.assertTrue(fourth.rewards().isEmpty());
        Assertions.assertEquals(0, fourth.rewardsLeft());
        Assertions.assertEquals(100, fourth.bestScore());
        Assertions.assertEquals(PlayerSaveService.DEFAULT_STARTING_GOLD + 3 * cost, gold(userId));

        // the day turns at 05:00 KST (20:00 UTC)
        clock.set(Instant.parse("2026-12-01T20:00:01Z"));
        MinigameService.FinishResult nextDay = playParryPerfectly(userId);
        Assertions.assertTrue(nextDay.rewarded());
        Assertions.assertEquals(2, nextDay.rewardsLeft());
    }

    @Test
    void gradeFKeepsTheDailyPlayAndGivesNothing() {
        String userId = "mg-fail";
        newSave(userId);
        MinigameService.StartResult start = minigameService.start(userId, "parry");
        clock.advance(Duration.ofSeconds(10));

        MinigameService.FinishResult result = minigameService.finish(userId, "parry", start.sessionId(), List.of(), 0);

        Assertions.assertEquals("F", result.grade());
        Assertions.assertFalse(result.rewarded());
        Assertions.assertFalse(result.practice());
        Assertions.assertEquals(3, result.rewardsLeft());
        Assertions.assertEquals(PlayerSaveService.DEFAULT_STARTING_GOLD, gold(userId));
    }

    @Test
    void startGivesTheWeeklyBossAndTheSwordsToThrow() {
        String userId = "mg-start";
        newSave(userId);
        Assertions.assertNotNull(minigameService.start(userId, "parry").boss());
        List<String> swords = minigameService.start(userId, "throw").swords();
        Assertions.assertEquals(35, swords.size());                       // 5+6+7+8+9
        Assertions.assertEquals("jade_normal_02", swords.get(swords.size() - 1));   // equipped last
        Assertions.assertThrows(IllegalArgumentException.class, () -> minigameService.start(userId, "nope"));
    }

    // ------------------------------------------------------------ helpers

    private MinigameService.FinishResult playParryPerfectly(String userId) {
        MinigameService.StartResult start = minigameService.start(userId, "parry");
        List<double[]> taps = inputsFor("parry", start.plan());
        clock.advance(Duration.ofMillis((long) taps.get(taps.size() - 1)[0] + 1_000));
        return minigameService.finish(userId, "parry", start.sessionId(), rows(taps), 100);
    }

    /** Inputs built from the plan: perfect for parry and stack, plain swipes and taps for slash and throw. */
    @SuppressWarnings("unchecked")
    private List<double[]> inputsFor(String gameId, Map<String, Object> plan) {
        List<double[]> out = new ArrayList<>();
        switch (gameId) {
            case "parry" -> {
                for (Map<String, Object> hit : (List<Map<String, Object>>) plan.get("hits")) {
                    if (!(Boolean) hit.get("feint")) {
                        out.add(new double[]{((Number) hit.get("t")).doubleValue()});
                    }
                }
            }
            case "stack" -> {
                // tap when the slab is exactly over the one below (x = 42 on the 180 px screen)
                boolean fromLeft = (Boolean) plan.get("firstFromLeft");
                double offset = ((Number) plan.get("firstOffset")).doubleValue();
                double appear = ((Number) plan.get("firstSlabMs")).doubleValue();
                for (int floor = 0; floor < 30; floor++) {
                    double speed = Math.min(120, 48 + 2.5 * floor);
                    double t = appear + (42 - offset) / speed * 1000;
                    out.add(new double[]{t});
                    appear = t + 300;
                    offset = 0;
                    fromLeft = !fromLeft;
                }
            }
            case "throw" -> {
                for (int i = 0; i < 12; i++) {
                    out.add(new double[]{300 + i * 450.0});
                }
            }
            case "slash" -> {
                for (Map<String, Object> target : (List<Map<String, Object>>) plan.get("targets")) {
                    double t = ((Number) target.get("t")).doubleValue() * 1000 + 600;
                    double x = ((Number) target.get("x")).doubleValue();
                    out.add(new double[]{t, x - 30, 150, 1});
                    out.add(new double[]{t + 16, x, 150, 1});
                    out.add(new double[]{t + 32, x + 30, 150, 1});
                    out.add(new double[]{t + 48, x + 30, 150, 0});
                }
                out.sort(Comparator.comparingDouble(row -> row[0]));
            }
            default -> throw new IllegalArgumentException(gameId);
        }
        return out;
    }

    private static List<double[]> copy(List<double[]> inputs) {
        return inputs.stream().map(double[]::clone).toList();
    }

    private static List<List<Double>> rows(List<double[]> inputs) {
        List<List<Double>> out = new ArrayList<>();
        for (double[] row : inputs) {
            List<Double> values = new ArrayList<>();
            for (double v : row) {
                values.add(v);
            }
            out.add(values);
        }
        return out;
    }

    private long gold(String userId) {
        return playerSaveService.goldOf(playerSaveService.getOrCreate(userId).materials());
    }

    private void newSave(String userId) {
        playerSaveService.upsert(new PlayerSaveData(
                userId, "jade_normal_02", Map.of("gold", PlayerSaveService.DEFAULT_STARTING_GOLD), Map.of(),
                Map.of("jade_normal_01", 1, "jade_normal_02", 1, "jade_normal_03", 1),
                List.of("jade_normal_01", "jade_normal_02"), List.of("jade_normal_01", "jade_normal_02"),
                List.of("jade_normal_01", "jade_normal_02"), "jade_normal_02", Map.of(), Instant.now()));
    }
}
