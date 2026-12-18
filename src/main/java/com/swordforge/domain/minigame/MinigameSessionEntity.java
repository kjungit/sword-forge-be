package com.swordforge.domain.minigame;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/** One minigame play from start to finish. A finished session cannot be finished again. */
@Entity
@Table(name = "minigame_sessions")
public class MinigameSessionEntity {

    @Id
    @Column(name = "session_id", nullable = false, length = 36)
    private String sessionId;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "game_id", nullable = false, length = 32)
    private String gameId;

    @Column(name = "seed", nullable = false)
    private long seed;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "server_score")
    private Integer serverScore;

    @Column(name = "client_score")
    private Integer clientScore;

    @Column(name = "grade", length = 2)
    private String grade;

    @Column(name = "practice", nullable = false)
    private boolean practice;

    @Column(name = "rewarded", nullable = false)
    private boolean rewarded;

    @Column(name = "details_json", nullable = false, columnDefinition = "text")
    private String detailsJson = "{}";

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected MinigameSessionEntity() {
    }

    public MinigameSessionEntity(String sessionId, String userId, String gameId, long seed, Instant createdAt) {
        this.sessionId = sessionId;
        this.userId = userId;
        this.gameId = gameId;
        this.seed = seed;
        this.createdAt = createdAt;
    }

    public void finish(Instant at, int serverScore, Integer clientScore, String grade, boolean practice, boolean rewarded,
                       String detailsJson) {
        this.finishedAt = at;
        this.serverScore = serverScore;
        this.clientScore = clientScore;
        this.grade = grade;
        this.practice = practice;
        this.rewarded = rewarded;
        this.detailsJson = detailsJson;
    }

    public String getSessionId() { return sessionId; }
    public String getUserId() { return userId; }
    public String getGameId() { return gameId; }
    public long getSeed() { return seed; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public Integer getServerScore() { return serverScore; }
    public Integer getClientScore() { return clientScore; }
    public String getGrade() { return grade; }
    public boolean isPractice() { return practice; }
    public boolean isRewarded() { return rewarded; }
    public String getDetailsJson() { return detailsJson; }
}
