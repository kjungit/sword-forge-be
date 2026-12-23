package com.swordforge.application.minigame;

/**
 * SplitMix64. The minigame plan (spawn table, attack order, disk angles) comes from this generator so the
 * server can replay a session from its seed. Unity must use the same algorithm (plan/09 5장):
 * <pre>
 * state += 0x9E3779B97F4A7C15
 * z = state; z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9; z = (z ^ (z >>> 27)) * 0x94D049BB133111EB; z ^= z >>> 31
 * nextDouble = (z >>> 11) * 2^-53
 * </pre>
 * Chances for rewards do NOT use this (the client knows the seed); they use a server-only random.
 */
public final class SeededRandom {

    private long state;

    public SeededRandom(long seed) {
        this.state = seed;
    }

    public long nextLong() {
        state += 0x9E3779B97F4A7C15L;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Uniform in [0, 1). */
    public double nextDouble() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }

    /** Uniform in [min, max). */
    public double range(double min, double max) {
        return min + nextDouble() * (max - min);
    }

    /** Uniform integer in [min, max] (both inclusive). */
    public int rangeInclusive(int min, int max) {
        return min + (int) Math.floor(nextDouble() * (max - min + 1));
    }
}
