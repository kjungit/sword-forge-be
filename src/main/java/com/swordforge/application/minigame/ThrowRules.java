package com.swordforge.application.minigame;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 검 던지기 (plan/09 4-3). A tap throws the next sword; it lands {@code flySeconds} later at the bottom of the
 * spinning disk. Landing within {@code blockDegrees} of a stuck sword fails and ends the game.
 *
 * <p>Fixed details (plan/09 5장 ‘서버가 정한 세부’):
 * <ul>
 *   <li>Per stage the seed gives, in order: the disk's start angle [0, 360), then each obstacle's angle, re-rolled
 *       (up to 20 times) until it is at least 2 × blockDegrees from the obstacles before it.</li>
 *   <li>Disk angle = start + ∫speed dt, speed piecewise constant from the stage table, repeating every
 *       {@code loop} seconds (no loop = the last speed forever).</li>
 *   <li>Stage 1 starts at 0 ms; the next stage starts 800 ms after the stage's last sword lands.
 *       A tap before the stage starts or while a sword is still flying is ignored.</li>
 *   <li>A sword sticks at disk angle (90° − disk angle at landing) mod 360.</li>
 *   <li>Score: perSword per stuck sword + perStage per cleared stage, at most 100.</li>
 * </ul>
 */
final class ThrowRules implements MinigameRules {

    private static final double FIRST_SIDE_DEGREES = 90.0;
    private static final long STAGE_BREAK_MS = 800;
    private static final int OBSTACLE_REROLLS = 20;

    private final JsonNode game;

    ThrowRules(JsonNode game) {
        this.game = game;
    }

    @Override
    public String id() {
        return "throw";
    }

    record Stage(int swords, double startAngle, List<Double> obstacles, JsonNode speed, double loop) {
    }

    List<Stage> stages(long seed) {
        double block = game.path("rules").path("blockDegrees").asDouble();
        SeededRandom random = new SeededRandom(seed);
        List<Stage> out = new ArrayList<>();
        for (JsonNode stage : game.path("stages")) {
            double start = random.range(0, 360);
            List<Double> obstacles = new ArrayList<>();
            for (int i = 0; i < stage.path("obstacles").asInt(); i++) {
                double angle = random.range(0, 360);
                for (int tries = 0; tries < OBSTACLE_REROLLS && tooClose(angle, obstacles, block * 2); tries++) {
                    angle = random.range(0, 360);
                }
                obstacles.add(angle);
            }
            out.add(new Stage(stage.path("swords").asInt(), start, List.copyOf(obstacles), stage.path("speed"),
                    stage.path("loop").asDouble(0)));
        }
        return out;
    }

    private static boolean tooClose(double angle, List<Double> others, double limit) {
        return others.stream().anyMatch(other -> gap(angle, other) < limit);
    }

    /** Smallest angle between two directions, 0..180. */
    static double gap(double a, double b) {
        double d = Math.abs(((a - b) % 360 + 360) % 360);
        return Math.min(d, 360 - d);
    }

    /** Degrees turned after {@code seconds} into the stage. */
    static double turned(JsonNode speed, double loop, double seconds) {
        if (loop <= 0) {
            return integrate(speed, seconds, Double.MAX_VALUE);
        }
        double full = Math.floor(seconds / loop);
        return full * integrate(speed, loop, loop) + integrate(speed, seconds - full * loop, loop);
    }

    /** ∫0..x of the piecewise speed whose last step lasts until {@code end}. */
    private static double integrate(JsonNode speed, double x, double end) {
        double total = 0;
        for (int i = 0; i < speed.size(); i++) {
            double from = speed.get(i).path("t").asDouble();
            double to = i + 1 < speed.size() ? speed.get(i + 1).path("t").asDouble() : end;
            double overlap = Math.min(x, to) - from;
            if (overlap > 0) {
                total += overlap * speed.get(i).path("degPerSec").asDouble();
            }
        }
        return total;
    }

    @Override
    public Map<String, Object> plan(long seed) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Stage stage : stages(seed)) {
            rows.add(Map.of("swords", stage.swords(), "startAngle", stage.startAngle(), "obstacles", stage.obstacles()));
        }
        return Map.of("stages", rows);
    }

    @Override
    public Result score(long seed, List<double[]> inputs) {
        JsonNode rules = game.path("rules");
        double block = rules.path("blockDegrees").asDouble();
        long flyMs = Math.round(rules.path("flySeconds").asDouble() * 1000);
        int perSword = game.path("points").path("perSword").asInt();
        int perStage = game.path("points").path("perStage").asInt();
        List<Stage> stages = stages(seed);
        int stageIndex = 0;
        double stageStart = 0;
        double readyAt = 0;
        int thrownInStage = 0;
        List<Double> stuck = new ArrayList<>(stages.get(0).obstacles());
        int swords = 0;
        int cleared = 0;
        boolean failed = false;
        for (double[] row : inputs) {
            double t = row[0];
            if (t < readyAt) {
                continue;
            }
            Stage stage = stages.get(stageIndex);
            double land = t + flyMs;
            double diskAngle = stage.startAngle() + turned(stage.speed(), stage.loop(), (land - stageStart) / 1000.0);
            double angle = ((FIRST_SIDE_DEGREES - diskAngle) % 360 + 360) % 360;
            if (tooClose(angle, stuck, block)) {
                failed = true;
                break;
            }
            stuck.add(angle);
            swords++;
            thrownInStage++;
            readyAt = land;
            if (thrownInStage == stage.swords()) {
                cleared++;
                stageIndex++;
                if (stageIndex == stages.size()) {
                    break;
                }
                stageStart = land + STAGE_BREAK_MS;
                readyAt = stageStart;
                thrownInStage = 0;
                stuck = new ArrayList<>(stages.get(stageIndex).obstacles());
            }
        }
        int score = SlashRules.clamp(swords * perSword + cleared * perStage);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("swords", swords);
        details.put("stagesCleared", cleared);
        details.put("failed", failed);
        return new Result(score, details);
    }
}
