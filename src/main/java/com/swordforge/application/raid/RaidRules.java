package com.swordforge.application.raid;

import com.swordforge.application.minigame.SeededRandom;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The 30 second raid battle (plan/04). One hit per tick; every weak point tick a tap in the window before
 * it makes that hit a sure crit. The crit roll is drawn on every hit either way, so taps never shift later rolls.
 * When the boss of a stage falls, the next stage starts at full HP with the time left (연속 토벌).
 * {@code damagePerPhase} is the hit before crits for each third of the stage HP (무명 changes weakness by phase;
 * other bosses use one value).
 */
public final class RaidRules {

    private RaidRules() {
    }

    /** The crit arrays follow damagePerPhase (one sword per phase when the player lines up several). */
    public record Params(int startStage, double stageOneHp, double stageHpGrowth, int battleSeconds, int hitsPerSecond,
                         int weakPointEverySeconds, double[] critChancePerPhase, double[] critDamagePerPhase,
                         double[] damagePerPhase) {

        /** One sword for every phase. */
        public Params(int startStage, double stageOneHp, double stageHpGrowth, int battleSeconds, int hitsPerSecond,
                      int weakPointEverySeconds, double critChance, double critDamage, double[] damagePerPhase) {
            this(startStage, stageOneHp, stageHpGrowth, battleSeconds, hitsPerSecond, weakPointEverySeconds,
                    filled(damagePerPhase.length, critChance), filled(damagePerPhase.length, critDamage), damagePerPhase);
        }

        private static double[] filled(int length, double value) {
            double[] result = new double[length];
            java.util.Arrays.fill(result, value);
            return result;
        }
    }

    /**
     * phase: 0-based third of the stage HP the hit landed in (always 0 for bosses without phases).
     * tapDamage: what this hit deals when its weak point is tapped (the same as damage for other hits), so the
     * client can keep its HP bar right while the battle plays.
     */
    public record Hit(long t, long damage, boolean crit, boolean weak, int stage, boolean killed, int phase, long tapDamage) {
    }

    public record Outcome(List<Hit> hits, List<Integer> cleared, int finalStage, long finalDealt, long finalHp,
                          long totalDamage, int tappedWeakPoints) {
    }

    public static long stageHp(double stageOneHp, double growth, int stage) {
        return (long) Math.floor(stageOneHp * Math.pow(1 + growth, stage - 1));
    }

    /** Ticks (1-based) that are weak point hits. */
    public static List<Integer> weakTicks(Params p) {
        List<Integer> ticks = new ArrayList<>();
        int every = p.weakPointEverySeconds() * p.hitsPerSecond();
        for (int i = every; i <= p.battleSeconds() * p.hitsPerSecond(); i += every) {
            ticks.add(i);
        }
        return ticks;
    }

    public static long tickTime(Params p, int tick) {
        return tick * 1000L / p.hitsPerSecond();
    }

    public static Outcome run(Params p, long seed, Set<Integer> tappedTicks) {
        SeededRandom random = new SeededRandom(seed);
        Set<Integer> weak = Set.copyOf(weakTicks(p));
        List<Hit> hits = new ArrayList<>();
        List<Integer> cleared = new ArrayList<>();
        int stage = p.startStage();
        long hp = stageHp(p.stageOneHp(), p.stageHpGrowth(), stage);
        long dealt = 0;
        long total = 0;
        int tapped = 0;
        int ticks = p.battleSeconds() * p.hitsPerSecond();
        for (int tick = 1; tick <= ticks; tick++) {
            int phase = (int) Math.min(p.damagePerPhase().length - 1, Math.floor(dealt * (double) p.damagePerPhase().length / hp));
            boolean critRoll = random.nextDouble() < p.critChancePerPhase()[phase];
            boolean isWeak = weak.contains(tick);
            boolean tap = isWeak && tappedTicks.contains(tick);
            if (tap) tapped++;
            boolean crit = critRoll || tap;
            long damage = (long) Math.floor(p.damagePerPhase()[phase] * (crit ? p.critDamagePerPhase()[phase] : 1.0));
            damage = Math.max(1, damage);
            dealt += damage;
            total += damage;
            boolean killed = dealt >= hp;
            long tapDamage = isWeak
                    ? Math.max(1, (long) Math.floor(p.damagePerPhase()[phase] * p.critDamagePerPhase()[phase]))
                    : damage;
            hits.add(new Hit(tickTime(p, tick), damage, crit, isWeak, stage, killed, phase, tapDamage));
            if (killed) {
                cleared.add(stage);
                stage++;
                hp = stageHp(p.stageOneHp(), p.stageHpGrowth(), stage);
                dealt = 0;
            }
        }
        return new Outcome(hits, cleared, stage, dealt, hp, total, tapped);
    }
}
