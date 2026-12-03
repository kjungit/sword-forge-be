package com.swordforge.application.minigame;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 봉인석 쌓기 (plan/09 4-4). A slab slides left and right; a tap drops it onto the one below and only the
 * overlap stays.
 *
 * <p>Fixed details (plan/09 5장 ‘서버가 정한 세부’):
 * <ul>
 *   <li>The base slab is {@code slabWidth} wide, centred on the 180 px screen. Slab n slides between x = 0 and
 *       x = 180 − width, bouncing, at min(speedMax, speedStart + speedPerFloor × (n − 1)) px/s.</li>
 *   <li>The seed gives, in order: whether slab 1 enters from the left (roll &lt; 0.5) and a start offset in
 *       [0, travel/2) px along its path. Later slabs alternate sides and start at their edge.</li>
 *   <li>Slab 1 appears at 500 ms; each next slab 300 ms after the previous drop. Taps before a slab appears
 *       are ignored.</li>
 *   <li>Offset ≤ perfectPx: perfect, the slab snaps onto the one below; from the regrowFromStreak-th perfect in
 *       a row the width grows by regrowPx (at most slabWidth). Otherwise only the overlap stays. No overlap ends
 *       the game.</li>
 *   <li>Score: floors × perFloor + perfects × perPerfect, at most max.</li>
 * </ul>
 */
final class StackRules implements MinigameRules {

    private static final double SCREEN_WIDTH = 180;
    private static final long FIRST_SLAB_MS = 500;
    private static final long NEXT_SLAB_MS = 300;

    private final JsonNode game;

    StackRules(JsonNode game) {
        this.game = game;
    }

    @Override
    public String id() {
        return "stack";
    }

    record Opening(boolean fromLeft, double offset) {
    }

    Opening opening(long seed) {
        double width = game.path("rules").path("slabWidth").asDouble();
        SeededRandom random = new SeededRandom(seed);
        boolean fromLeft = random.nextDouble() < 0.5;
        double offset = random.range(0, (SCREEN_WIDTH - width) / 2);
        return new Opening(fromLeft, offset);
    }

    @Override
    public Map<String, Object> plan(long seed) {
        Opening opening = opening(seed);
        return Map.of("firstFromLeft", opening.fromLeft(), "firstOffset", opening.offset(), "firstSlabMs", FIRST_SLAB_MS,
                "nextSlabMs", NEXT_SLAB_MS);
    }

    /** Left edge of a slab that entered from one side and has travelled {@code distance} px. */
    static double slabX(double width, boolean fromLeft, double distance) {
        double travel = SCREEN_WIDTH - width;
        if (travel <= 0) {
            return 0;
        }
        double p = distance % (2 * travel);
        double x = p <= travel ? p : 2 * travel - p;
        return fromLeft ? x : travel - x;
    }

    @Override
    public Result score(long seed, List<double[]> inputs) {
        JsonNode rules = game.path("rules");
        JsonNode points = game.path("points");
        double maxWidth = rules.path("slabWidth").asDouble();
        double perfectPx = rules.path("perfectPx").asDouble();
        double regrowPx = rules.path("regrowPx").asDouble();
        int regrowFrom = rules.path("regrowFromStreak").asInt();
        double speedStart = rules.path("speedStart").asDouble();
        double speedPerFloor = rules.path("speedPerFloor").asDouble();
        double speedMax = rules.path("speedMax").asDouble();
        Opening opening = opening(seed);

        double belowX = (SCREEN_WIDTH - maxWidth) / 2;
        double belowWidth = maxWidth;
        double width = maxWidth;
        int floors = 0;
        int perfects = 0;
        int streak = 0;
        boolean fromLeft = opening.fromLeft();
        double offset = opening.offset();
        double appearAt = FIRST_SLAB_MS;
        boolean collapsed = false;
        for (double[] row : inputs) {
            double t = row[0];
            if (t < appearAt) {
                continue;
            }
            double speed = Math.min(speedMax, speedStart + speedPerFloor * floors);
            double x = slabX(width, fromLeft, offset + speed * (t - appearAt) / 1000.0);
            double left = Math.max(x, belowX);
            double right = Math.min(x + width, belowX + belowWidth);
            if (right - left <= 0) {
                collapsed = true;
                break;
            }
            if (Math.abs(x - belowX) <= perfectPx) {
                x = belowX;
                streak++;
                perfects++;
                if (streak >= regrowFrom) {
                    width = Math.min(maxWidth, width + regrowPx);
                }
            } else {
                x = left;
                width = right - left;
                streak = 0;
            }
            floors++;
            belowX = x;
            belowWidth = width;
            fromLeft = !fromLeft;
            offset = 0;
            appearAt = t + NEXT_SLAB_MS;
        }
        int score = Math.min(points.path("max").asInt(100),
                floors * points.path("perFloor").asInt() + perfects * points.path("perPerfect").asInt());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("floors", floors);
        details.put("perfects", perfects);
        details.put("collapsed", collapsed);
        return new Result(score, details);
    }
}
