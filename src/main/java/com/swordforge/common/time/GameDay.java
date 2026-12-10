package com.swordforge.common.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** The game day turns at 05:00 KST (daily limits, minigame rewards). */
public final class GameDay {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    public static final int RESET_HOUR = 5;

    private GameDay() {
    }

    public static LocalDate of(Instant instant, int resetHour) {
        return instant.atZone(KST).minusHours(resetHour).toLocalDate();
    }

    /** When the game week (Monday 05:00 KST) containing this instant started. */
    public static Instant weekStart(Instant instant) {
        LocalDate monday = of(instant, RESET_HOUR).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
        return monday.atStartOfDay(KST).plusHours(RESET_HOUR).toInstant();
    }

    /** When the game day containing this instant started. */
    public static Instant start(Instant instant) {
        return of(instant, RESET_HOUR).atStartOfDay(KST).plusHours(RESET_HOUR).toInstant();
    }
}
