package com.swordforge.domain.forge;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A forge facility's level for one player (no row = Lv 1 once unlocked). */
@Entity
@Table(name = "forge_facilities")
public class ForgeFacilityEntity {

    @Id
    @Column(name = "facility_key", nullable = false, length = 170)
    private String facilityKey;

    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "facility_id", nullable = false, length = 32)
    private String facilityId;

    @Column(name = "level", nullable = false)
    private int level = 1;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ForgeFacilityEntity() {
    }

    public ForgeFacilityEntity(String userId, String facilityId) {
        this.facilityKey = keyOf(userId, facilityId);
        this.userId = userId;
        this.facilityId = facilityId;
    }

    public static String keyOf(String userId, String facilityId) {
        return userId + "/" + facilityId;
    }

    public int getLevel() { return level; }
    public void setLevel(int value) { this.level = value; }
}
