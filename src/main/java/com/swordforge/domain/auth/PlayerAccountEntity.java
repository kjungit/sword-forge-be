package com.swordforge.domain.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A player account: a guest made by a device, later linkable to Google or Apple. */
@Entity
@Table(name = "player_accounts")
public class PlayerAccountEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "provider", nullable = false, length = 16)
    private String provider;

    @Column(name = "device_hash", length = 64)
    private String deviceHash;

    @Column(name = "google_subject")
    private String googleSubject;

    @Column(name = "apple_subject")
    private String appleSubject;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "last_login_at", nullable = false)
    private Instant lastLoginAt;

    protected PlayerAccountEntity() {
    }

    public PlayerAccountEntity(String userId, String provider, String deviceHash, Instant now) {
        this.userId = userId;
        this.provider = provider;
        this.deviceHash = deviceHash;
        this.createdAt = now;
        this.lastLoginAt = now;
    }

    public String getUserId() { return userId; }
    public String getProvider() { return provider; }
    public Instant getCreatedAt() { return createdAt; }
    public void setLastLoginAt(Instant value) { this.lastLoginAt = value; }
}
