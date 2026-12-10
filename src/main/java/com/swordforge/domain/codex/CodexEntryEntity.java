package com.swordforge.domain.codex;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** One codex cell: a sword × form the player has obtained (kept even if the sword is lost). */
@Entity
@Table(name = "codex_entries")
public class CodexEntryEntity {

    @Id
    @Column(name = "entry_key", nullable = false, length = 240)
    private String entryKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "weapon_id", nullable = false, length = 64)
    private String weaponId;

    @Column(name = "form", nullable = false, length = 16)
    private String form;

    @Column(name = "first_at", nullable = false)
    private Instant firstAt;

    @Column(name = "claimed", nullable = false)
    private boolean claimed;

    protected CodexEntryEntity() {
    }

    public CodexEntryEntity(String userId, String weaponId, String form, Instant firstAt) {
        this.entryKey = keyOf(userId, weaponId, form);
        this.userId = userId;
        this.weaponId = weaponId;
        this.form = form;
        this.firstAt = firstAt;
    }

    public static String keyOf(String userId, String weaponId, String form) {
        return userId + "/" + weaponId + "/" + form;
    }

    public String getUserId() { return userId; }
    public String getWeaponId() { return weaponId; }
    public String getForm() { return form; }
    public Instant getFirstAt() { return firstAt; }
    public boolean isClaimed() { return claimed; }
    public void setClaimed(boolean value) { this.claimed = value; }
}
