package com.swordforge.application.minigame;

import java.util.List;
import java.util.Map;

/**
 * Rules of one minigame (plan/09 4장). Pure: the same seed and the same inputs always give the same score.
 * Times are milliseconds from the start of play; positions are world pixels (180x390).
 */
public interface MinigameRules {

    String id();

    /** What the client needs to draw this session, derived from the seed (spawn table, attack order, disk angles). */
    Map<String, Object> plan(long seed);

    /** Replays the inputs against the seed's plan. Each input is one row: [t] or, for slash, [t, x, y, down]. */
    Result score(long seed, List<double[]> inputs);

    /** Score 0..100 and counts for the log. */
    record Result(int score, Map<String, Object> details) {
    }
}
