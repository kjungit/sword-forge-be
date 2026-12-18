package com.swordforge.application.minigame;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 검기 베기 (plan/09 4-1). Targets are launched from the bottom by the seed's spawn table and fly on a parabola;
 * a finger segment that crosses a target's circle cuts it.
 *
 * <p>Fixed details (plan/09 5장 ‘서버가 정한 세부’):
 * <ul>
 *   <li>Spawn table: each wave fires every {@code every} seconds from {@code from} (exclusive of {@code to});
 *       each volley has {@code count} targets, 0.15 s apart. Per target the seed gives, in order: type (weighted
 *       {@code mix} in file order), x, vx, vy.</li>
 *   <li>Flight: velocities and gravity are per frame at {@code gravityFps}; position at time s after launch is
 *       x = x0 + vx·g·s, y = fromY + vy·g·s + ½·gravity·g²·s² (g = gravityFps). Checked once per sim frame (60 fps).
 *       A target is gone once it falls below 390 + radius.</li>
 *   <li>Finger: rows [t, x, y, down]. Consecutive down rows at most 50 ms apart form a segment; a longer gap or
 *       down = 0 ends the stroke. A segment counts only if it moves at least {@code swipeMinMove} px per frame.
 *       It is tested against the targets at the frame of its end time.</li>
 *   <li>Score: raw ÷ (sum of non-curse points in the table) × 100, rounded down, 0..100.</li>
 * </ul>
 */
final class SlashRules implements MinigameRules {

    private static final double STAGGER_SECONDS = 0.15;
    private static final double MAX_SEGMENT_GAP_MS = 50;
    private static final double SCREEN_HEIGHT = 390;

    private final JsonNode game;
    private final int fps;

    SlashRules(JsonNode game, int fps) {
        this.game = game;
        this.fps = fps;
    }

    @Override
    public String id() {
        return "slash";
    }

    record Target(int index, String type, double t, double x, double vx, double vy, double radius, int points, int curse) {
    }

    List<Target> spawnTable(long seed) {
        SeededRandom random = new SeededRandom(seed);
        Map<String, JsonNode> types = new LinkedHashMap<>();
        game.path("targets").forEach(target -> types.put(target.path("id").asText(), target));
        JsonNode launch = game.path("launch");
        List<Target> out = new ArrayList<>();
        for (JsonNode wave : game.path("waves")) {
            double from = wave.path("from").asDouble();
            double to = wave.path("to").asDouble();
            double every = wave.path("every").asDouble();
            int minCount = wave.path("count").get(0).asInt();
            int maxCount = wave.path("count").get(1).asInt();
            for (int volley = 0; from + volley * every < to; volley++) {
                double start = from + volley * every;
                int count = random.rangeInclusive(minCount, maxCount);
                for (int k = 0; k < count; k++) {
                    String type = pick(wave.path("mix"), random.nextDouble());
                    JsonNode spec = types.get(type);
                    double x = random.range(launch.path("x").get(0).asDouble(), launch.path("x").get(1).asDouble());
                    double vx = random.range(launch.path("vx").get(0).asDouble(), launch.path("vx").get(1).asDouble());
                    double vy = random.range(launch.path("vy").get(0).asDouble(), launch.path("vy").get(1).asDouble());
                    out.add(new Target(out.size(), type, start + k * STAGGER_SECONDS, x, vx, vy,
                            spec.path("radius").asDouble(), spec.path("points").asInt(), spec.path("curse").asInt(0)));
                }
            }
        }
        return out;
    }

    private static String pick(JsonNode mix, double roll) {
        double total = 0;
        for (var it = mix.fields(); it.hasNext(); ) {
            total += it.next().getValue().asDouble();
        }
        double acc = 0;
        String last = null;
        for (var it = mix.fields(); it.hasNext(); ) {
            var entry = it.next();
            acc += entry.getValue().asDouble() / total;
            last = entry.getKey();
            if (roll < acc) {
                return last;
            }
        }
        return last;
    }

    @Override
    public Map<String, Object> plan(long seed) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Target target : spawnTable(seed)) {
            rows.add(Map.of("i", target.index(), "type", target.type(), "t", target.t(),
                    "x", target.x(), "vx", target.vx(), "vy", target.vy()));
        }
        return Map.of("targets", rows, "maxRaw", maxRaw(spawnTable(seed)));
    }

    private static int maxRaw(List<Target> table) {
        return table.stream().filter(t -> t.curse() == 0).mapToInt(Target::points).sum();
    }

    /** Target centre at a sim frame, or null when not launched yet or already gone. */
    private double[] position(Target target, int frame) {
        double launchFrame = Math.ceil(target.t() * fps);
        if (frame < launchFrame) {
            return null;
        }
        JsonNode rules = game.path("rules");
        double g = rules.path("gravityFps").asDouble();
        double gravity = rules.path("gravity").asDouble();
        double fromY = game.path("launch").path("fromY").asDouble();
        double s = (frame - launchFrame) / fps;
        double x = target.x() + target.vx() * g * s;
        double y = fromY + target.vy() * g * s + 0.5 * gravity * g * g * s * s;
        double vyNow = target.vy() * g + gravity * g * g * s;
        if (vyNow > 0 && y > SCREEN_HEIGHT + target.radius()) {
            return null;
        }
        return new double[]{x, y};
    }

    @Override
    public Result score(long seed, List<double[]> inputs) {
        JsonNode rules = game.path("rules");
        double seconds = game.path("seconds").asDouble();
        double minMove = rules.path("swipeMinMove").asDouble();
        int maxCurses = rules.path("maxCurses").asInt();
        int comboFrom = rules.path("comboFrom").asInt();
        int comboBonus = rules.path("comboBonus").asInt();
        List<Target> table = spawnTable(seed);
        boolean[] cut = new boolean[table.size()];
        int raw = 0;
        int curses = 0;
        int cuts = 0;
        int strokeCuts = 0;
        int bestCombo = 0;
        double[] prev = null;
        for (double[] row : inputs) {
            double t = row[0];
            if (t > seconds * 1000 || curses >= maxCurses) {
                break;
            }
            boolean down = row[3] != 0;
            if (!down || prev == null || t - prev[0] > MAX_SEGMENT_GAP_MS) {
                strokeCuts = 0;                       // a new stroke (or none)
                prev = down ? row : null;
                continue;
            }
            double dtMs = t - prev[0];
            double frames = Math.max(dtMs * fps / 1000.0, 1.0);
            double dx = row[1] - prev[1];
            double dy = row[2] - prev[2];
            if (Math.sqrt(dx * dx + dy * dy) / frames >= minMove) {
                int frame = (int) Math.round(t * fps / 1000.0);
                for (Target target : table) {
                    if (cut[target.index()]) {
                        continue;
                    }
                    double[] centre = position(target, frame);
                    if (centre == null || !crosses(prev[1], prev[2], row[1], row[2], centre[0], centre[1], target.radius())) {
                        continue;
                    }
                    cut[target.index()] = true;
                    raw += target.points();
                    if (target.curse() > 0) {
                        curses += target.curse();
                        continue;
                    }
                    cuts++;
                    strokeCuts++;
                    bestCombo = Math.max(bestCombo, strokeCuts);
                    if (strokeCuts >= comboFrom) {
                        raw += comboBonus;
                    }
                }
            }
            prev = row;
        }
        int max = maxRaw(table);
        int score = max <= 0 ? 0 : clamp((int) Math.floor(raw * 100.0 / max));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("raw", raw);
        details.put("maxRaw", max);
        details.put("cuts", cuts);
        details.put("curses", curses);
        details.put("bestCombo", bestCombo);
        return new Result(score, details);
    }

    /** Whether segment (x1,y1)-(x2,y2) passes within r of (cx,cy). */
    static boolean crosses(double x1, double y1, double x2, double y2, double cx, double cy, double r) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lengthSq = dx * dx + dy * dy;
        double u = lengthSq == 0 ? 0 : ((cx - x1) * dx + (cy - y1) * dy) / lengthSq;
        u = Math.max(0, Math.min(1, u));
        double px = x1 + u * dx - cx;
        double py = y1 + u * dy - cy;
        return px * px + py * py <= r * r;
    }

    static int clamp(int score) {
        return Math.max(0, Math.min(100, score));
    }
}
