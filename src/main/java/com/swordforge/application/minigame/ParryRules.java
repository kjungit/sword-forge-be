package com.swordforge.application.minigame;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 받아치기 (plan/09 4-2). The boss attacks 12 times; a ring shrinks for {@code telegraphSeconds} and the tap must
 * land on the hit time.
 *
 * <p>Fixed details (plan/09 5장 ‘서버가 정한 세부’):
 * <ul>
 *   <li>Attack n (1..12) starts at 1.0 s, then each next attack after an interval going linearly from
 *       {@code intervalStart} to {@code intervalEnd}; after a double attack add 0.4 s. Hit time = start + telegraph.</li>
 *   <li>From attack {@code feintFrom} the seed makes it a feint with {@code feintChance} (one roll per attack from
 *       there, in order). From attack {@code doubleFrom} every non-feint attack is double: a second hit 0.4 s later.</li>
 *   <li>Taps are matched to hits in time order. For a real hit the first unused tap in [hit − telegraph, hit + good]
 *       decides: within ±perfect = perfect, within ±good = good, otherwise (too early) a miss; no tap = miss.
 *       A miss costs a heart. For a feint, any unused tap within ±good costs a heart; none earns the feint points.</li>
 *   <li>Score: points ÷ (perfect × real hits + feint × feints + survive) × 100, rounded down.</li>
 * </ul>
 */
final class ParryRules implements MinigameRules {

    private static final double FIRST_ATTACK_SECONDS = 1.0;
    private static final double DOUBLE_GAP_SECONDS = 0.4;

    private final JsonNode game;

    ParryRules(JsonNode game) {
        this.game = game;
    }

    @Override
    public String id() {
        return "parry";
    }

    record Hit(int attack, long timeMs, boolean feint, boolean second) {
    }

    List<Hit> hits(long seed) {
        JsonNode rules = game.path("rules");
        int attacks = rules.path("attacks").asInt();
        double telegraph = rules.path("telegraphSeconds").asDouble();
        double intervalStart = rules.path("intervalStart").asDouble();
        double intervalEnd = rules.path("intervalEnd").asDouble();
        int feintFrom = rules.path("feintFrom").asInt();
        double feintChance = rules.path("feintChance").asDouble();
        int doubleFrom = rules.path("doubleFrom").asInt();
        SeededRandom random = new SeededRandom(seed);
        List<Hit> out = new ArrayList<>();
        double start = FIRST_ATTACK_SECONDS;
        boolean previousDouble = false;
        for (int n = 1; n <= attacks; n++) {
            if (n > 1) {
                double interval = intervalStart + (intervalEnd - intervalStart) * (n - 1) / (double) (attacks - 1);
                start += interval + (previousDouble ? DOUBLE_GAP_SECONDS : 0);
            }
            boolean feint = n >= feintFrom && random.nextDouble() < feintChance;
            boolean isDouble = !feint && n >= doubleFrom;
            long hitMs = Math.round((start + telegraph) * 1000);
            out.add(new Hit(n, hitMs, feint, false));
            if (isDouble) {
                out.add(new Hit(n, hitMs + Math.round(DOUBLE_GAP_SECONDS * 1000), false, true));
            }
            previousDouble = isDouble;
        }
        return out;
    }

    @Override
    public Map<String, Object> plan(long seed) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Hit hit : hits(seed)) {
            rows.add(Map.of("attack", hit.attack(), "t", hit.timeMs(), "feint", hit.feint(), "second", hit.second()));
        }
        return Map.of("hits", rows, "maxPoints", maxPoints(hits(seed)));
    }

    private int maxPoints(List<Hit> hits) {
        JsonNode points = game.path("points");
        int max = points.path("survive").asInt();
        for (Hit hit : hits) {
            max += hit.feint() ? points.path("feintDodged").asInt() : points.path("perfect").asInt();
        }
        return max;
    }

    @Override
    public Result score(long seed, List<double[]> inputs) {
        JsonNode rules = game.path("rules");
        JsonNode points = game.path("points");
        long telegraphMs = Math.round(rules.path("telegraphSeconds").asDouble() * 1000);
        long perfectMs = rules.path("perfectMs").asLong();
        long goodMs = rules.path("goodMs").asLong();
        int hearts = rules.path("hearts").asInt();
        List<Hit> hits = hits(seed);
        double[] taps = inputs.stream().mapToDouble(row -> row[0]).toArray();
        int next = 0;
        int earned = 0;
        int perfect = 0;
        int good = 0;
        int missed = 0;
        int feintsDodged = 0;
        for (Hit hit : hits) {
            if (hearts <= 0) {
                break;
            }
            if (hit.feint()) {
                while (next < taps.length && taps[next] < hit.timeMs() - goodMs) {
                    next++;                                   // taps long before the feint are ignored
                }
                if (next < taps.length && taps[next] <= hit.timeMs() + goodMs) {
                    next++;
                    hearts--;
                    missed++;
                } else {
                    earned += points.path("feintDodged").asInt();
                    feintsDodged++;
                }
                continue;
            }
            while (next < taps.length && taps[next] < hit.timeMs() - telegraphMs) {
                next++;                                       // taps before the ring appears are ignored
            }
            if (next < taps.length && taps[next] <= hit.timeMs() + goodMs) {
                double offset = Math.abs(taps[next] - hit.timeMs());
                next++;
                if (offset <= perfectMs) {
                    earned += points.path("perfect").asInt();
                    perfect++;
                    continue;
                }
                if (offset <= goodMs) {
                    earned += points.path("good").asInt();
                    good++;
                    continue;
                }
            }
            hearts--;
            missed++;
        }
        boolean survived = hearts > 0;
        if (survived) {
            earned += points.path("survive").asInt();
        }
        int max = maxPoints(hits);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("points", earned);
        details.put("maxPoints", max);
        details.put("perfect", perfect);
        details.put("good", good);
        details.put("missed", missed);
        details.put("feintsDodged", feintsDodged);
        details.put("survived", survived);
        return new Result(SlashRules.clamp((int) Math.floor(earned * 100.0 / max)), details);
    }
}
