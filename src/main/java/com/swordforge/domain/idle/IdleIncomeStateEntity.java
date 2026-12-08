package com.swordforge.domain.idle;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "idle_income_states")
public class IdleIncomeStateEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "last_claimed_at", nullable = false)
    private Instant lastClaimedAt;

    /** Idle seconds toward the next region material (carried between claims). */
    @Column(name = "material_progress_seconds", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private long materialProgressSeconds;

    protected IdleIncomeStateEntity() {
    }

    public IdleIncomeStateEntity(String userId, Instant lastClaimedAt) {
        this.userId = userId;
        this.lastClaimedAt = lastClaimedAt;
    }

    public String getUserId() {
        return userId;
    }

    public Instant getLastClaimedAt() {
        return lastClaimedAt;
    }

    public long getMaterialProgressSeconds() {
        return materialProgressSeconds;
    }

    public void setMaterialProgressSeconds(long materialProgressSeconds) {
        this.materialProgressSeconds = materialProgressSeconds;
    }

    public void setLastClaimedAt(Instant lastClaimedAt) {
        this.lastClaimedAt = lastClaimedAt;
    }
}
