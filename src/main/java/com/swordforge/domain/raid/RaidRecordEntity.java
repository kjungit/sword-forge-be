package com.swordforge.domain.raid;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A player's standing against one boss: highest stage cleared, and the best run (for sweeps). */
@Entity
@Table(name = "raid_records")
public class RaidRecordEntity {

    @Id
    @Column(name = "record_key", nullable = false, length = 170)
    private String recordKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "boss_id", nullable = false, length = 32)
    private String bossId;

    @Column(name = "highest_cleared", nullable = false)
    private int highestCleared;

    @Column(name = "best_stage", nullable = false)
    private int bestStage;

    @Column(name = "best_chests", nullable = false)
    private int bestChests;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected RaidRecordEntity() {
    }

    public RaidRecordEntity(String userId, String bossId) {
        this.recordKey = keyOf(userId, bossId);
        this.userId = userId;
        this.bossId = bossId;
    }

    public static String keyOf(String userId, String bossId) {
        return userId + "/" + bossId;
    }

    public int getHighestCleared() { return highestCleared; }
    public void setHighestCleared(int value) { this.highestCleared = value; }
    public int getBestStage() { return bestStage; }
    public int getBestChests() { return bestChests; }

    /** Keeps the better run: a later stage, or more chests on the same stage. */
    public boolean offerBest(int stage, int chests) {
        if (stage > bestStage || (stage == bestStage && chests > bestChests)) {
            bestStage = stage;
            bestChests = chests;
            return true;
        }
        return false;
    }
}
