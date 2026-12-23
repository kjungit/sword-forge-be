package com.swordforge.domain.raid;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

/** One raid battle: started (entry used) and later finished with the weak point taps. */
@Entity
@Table(name = "raid_sessions")
public class RaidSessionEntity {

    @Id
    @Column(name = "session_id", nullable = false, length = 36)
    private String sessionId;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "boss_id", nullable = false, length = 32)
    private String bossId;

    @Column(name = "seed", nullable = false)
    private long seed;

    @Column(name = "start_stage", nullable = false)
    private int startStage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "details_json", nullable = false, columnDefinition = "text")
    private String detailsJson = "{}";

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected RaidSessionEntity() {
    }

    public RaidSessionEntity(String userId, String bossId, long seed, int startStage, Instant createdAt) {
        this.sessionId = UUID.randomUUID().toString();
        this.userId = userId;
        this.bossId = bossId;
        this.seed = seed;
        this.startStage = startStage;
        this.createdAt = createdAt;
    }

    public String getSessionId() { return sessionId; }
    public String getUserId() { return userId; }
    public String getBossId() { return bossId; }
    public long getSeed() { return seed; }
    public int getStartStage() { return startStage; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant value) { this.finishedAt = value; }
    public String getDetailsJson() { return detailsJson; }
    public void setDetailsJson(String value) { this.detailsJson = value; }
}
