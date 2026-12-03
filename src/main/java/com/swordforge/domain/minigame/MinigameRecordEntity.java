package com.swordforge.domain.minigame;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDate;

/**
 * A player's standing in one minigame: rewarded plays on the current day (resets at 05:00 KST) and best score.
 * Optimistic locking keeps two finishes at once from both taking the last reward.
 */
@Entity
@Table(name = "minigame_records")
public class MinigameRecordEntity {

    @Id
    @Column(name = "record_key", nullable = false, length = 170)
    private String recordKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "game_id", nullable = false, length = 32)
    private String gameId;

    @Column(name = "day_key", nullable = false)
    private LocalDate dayKey;

    @Column(name = "rewarded_today", nullable = false)
    private int rewardedToday;

    @Column(name = "best_score", nullable = false)
    private int bestScore;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected MinigameRecordEntity() {
    }

    public MinigameRecordEntity(String userId, String gameId, LocalDate dayKey) {
        this.recordKey = keyOf(userId, gameId);
        this.userId = userId;
        this.gameId = gameId;
        this.dayKey = dayKey;
    }

    public static String keyOf(String userId, String gameId) {
        return userId + "/" + gameId;
    }

    /** Rewarded plays today; a new day starts from 0. */
    public int rewardedOn(LocalDate day) {
        return day.equals(dayKey) ? rewardedToday : 0;
    }

    public void countReward(LocalDate day) {
        if (!day.equals(dayKey)) {
            dayKey = day;
            rewardedToday = 0;
        }
        rewardedToday++;
    }

    /** Returns true when this score beats the best. */
    public boolean offerScore(int score) {
        if (score > bestScore) {
            bestScore = score;
            return true;
        }
        return false;
    }

    public String getUserId() { return userId; }
    public String getGameId() { return gameId; }
    public int getBestScore() { return bestScore; }
}
