package com.swordforge.domain.mission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A mission reward taken in one period (daily: the game day, weekly: the week's Monday). */
@Entity
@Table(name = "mission_claims")
public class MissionClaimEntity {

    @Id
    @Column(name = "claim_key", nullable = false, length = 240)
    private String claimKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "mission_id", nullable = false, length = 48)
    private String missionId;

    @Column(name = "period_key", nullable = false, length = 16)
    private String periodKey;

    @Column(name = "claimed_at", nullable = false)
    private Instant claimedAt;

    protected MissionClaimEntity() {
    }

    public MissionClaimEntity(String userId, String missionId, String periodKey, Instant claimedAt) {
        this.claimKey = keyOf(userId, missionId, periodKey);
        this.userId = userId;
        this.missionId = missionId;
        this.periodKey = periodKey;
        this.claimedAt = claimedAt;
    }

    public static String keyOf(String userId, String missionId, String periodKey) {
        return userId + "/" + missionId + "/" + periodKey;
    }
}
