package com.swordforge.domain.option;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** 검혼 정수: one option line (kind, roll, level) kept from a destroyed sword of {@code grade}. */
@Entity
@Table(name = "sword_essences")
public class SwordEssenceEntity {

    @Id
    @Column(name = "essence_id", nullable = false, length = 36)
    private String essenceId;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "option_id", nullable = false, length = 32)
    private String optionId;

    @Column(name = "roll", nullable = false)
    private double roll;

    @Column(name = "level", nullable = false)
    private int level;

    @Column(name = "grade", nullable = false, length = 16)
    private String grade;

    @Column(name = "source_weapon_id", nullable = false, length = 64)
    private String sourceWeaponId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SwordEssenceEntity() {
    }

    public SwordEssenceEntity(String userId, String optionId, double roll, int level, String grade,
                              String sourceWeaponId, Instant createdAt) {
        this.essenceId = UUID.randomUUID().toString();
        this.userId = userId;
        this.optionId = optionId;
        this.roll = roll;
        this.level = level;
        this.grade = grade;
        this.sourceWeaponId = sourceWeaponId;
        this.createdAt = createdAt;
    }

    public String getEssenceId() { return essenceId; }
    public String getUserId() { return userId; }
    public String getOptionId() { return optionId; }
    public double getRoll() { return roll; }
    public int getLevel() { return level; }
    public String getGrade() { return grade; }
    public String getSourceWeaponId() { return sourceWeaponId; }
    public Instant getCreatedAt() { return createdAt; }
}
