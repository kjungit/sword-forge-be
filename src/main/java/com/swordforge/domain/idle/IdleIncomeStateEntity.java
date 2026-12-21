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

    /** Progress toward the next region material in 1/1000 s at the base rate (carried between claims). */
    @Column(name = "material_progress_milli", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private long materialProgressMilli;

    /** 봉인석 균열: progress toward the next break in 1/1000 s at speed 1 (carried between claims). */
    @Column(name = "stone_progress_milli", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private long stoneProgressMilli;

    /** 침입자: idle seconds toward the next intruder roll (carried between claims). */
    @Column(name = "intruder_progress_seconds", nullable = false)
    @org.hibernate.annotations.ColumnDefault("0")
    private long intruderProgressSeconds;

    /** The hunting ground the sword strikes (plan/04 사냥터). */
    @Column(name = "region", nullable = false)
    @org.hibernate.annotations.ColumnDefault("1")
    private int region = 1;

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
        return materialProgressMilli / 1000;
    }

    public long getMaterialProgressMilli() {
        return materialProgressMilli;
    }

    public void setMaterialProgressMilli(long value) {
        this.materialProgressMilli = value;
    }

    public long getStoneProgressMilli() {
        return stoneProgressMilli;
    }

    public void setStoneProgressMilli(long value) {
        this.stoneProgressMilli = value;
    }

    public long getIntruderProgressSeconds() {
        return intruderProgressSeconds;
    }

    public void setIntruderProgressSeconds(long value) {
        this.intruderProgressSeconds = value;
    }

    public int getRegion() {
        return region < 1 ? 1 : region;
    }

    public void setRegion(int region) {
        this.region = region;
    }

    public void setLastClaimedAt(Instant lastClaimedAt) {
        this.lastClaimedAt = lastClaimedAt;
    }
}
