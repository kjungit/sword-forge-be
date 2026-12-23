package com.swordforge.domain.codex;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A claimed codex milestone, e.g. {@code jade_50}. */
@Entity
@Table(name = "codex_milestones")
public class CodexMilestoneEntity {

    @Id
    @Column(name = "milestone_key", nullable = false, length = 200)
    private String milestoneKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "milestone_id", nullable = false, length = 48)
    private String milestoneId;

    @Column(name = "claimed_at", nullable = false)
    private Instant claimedAt;

    protected CodexMilestoneEntity() {
    }

    public CodexMilestoneEntity(String userId, String milestoneId, Instant claimedAt) {
        this.milestoneKey = userId + "/" + milestoneId;
        this.userId = userId;
        this.milestoneId = milestoneId;
        this.claimedAt = claimedAt;
    }

    public String getMilestoneId() { return milestoneId; }
}
