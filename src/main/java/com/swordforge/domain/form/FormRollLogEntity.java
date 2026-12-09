package com.swordforge.domain.form;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** One form roll (뽑기 기록). source: enhance, evolution, exchange, restart. */
@Entity
@Table(name = "form_roll_logs")
public class FormRollLogEntity {

    @Id
    @Column(name = "roll_id", nullable = false, length = 36)
    private String rollId;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "weapon_id", nullable = false, length = 64)
    private String weaponId;

    @Column(name = "form", nullable = false, length = 16)
    private String form;

    @Column(name = "source", nullable = false, length = 32)
    private String source;

    @Column(name = "pity", nullable = false)
    private boolean pity;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected FormRollLogEntity() {
    }

    public FormRollLogEntity(String userId, String weaponId, String form, String source, boolean pity, Instant createdAt) {
        this.rollId = UUID.randomUUID().toString();
        this.userId = userId;
        this.weaponId = weaponId;
        this.form = form;
        this.source = source;
        this.pity = pity;
        this.createdAt = createdAt;
    }

    public String getUserId() { return userId; }
    public String getWeaponId() { return weaponId; }
    public String getForm() { return form; }
    public String getSource() { return source; }
    public boolean isPity() { return pity; }
    public Instant getCreatedAt() { return createdAt; }
}
