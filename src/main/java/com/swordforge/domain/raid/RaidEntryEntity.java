package com.swordforge.domain.raid;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDate;

/** Raid entries used on the current day (shared by every boss; sweeps count too). */
@Entity
@Table(name = "raid_entries")
public class RaidEntryEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "day_key", nullable = false)
    private LocalDate dayKey;

    @Column(name = "used", nullable = false)
    private int used;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected RaidEntryEntity() {
    }

    public RaidEntryEntity(String userId, LocalDate dayKey) {
        this.userId = userId;
        this.dayKey = dayKey;
    }

    public int usedOn(LocalDate day) {
        return day.equals(dayKey) ? used : 0;
    }

    public void use(LocalDate day) {
        if (!day.equals(dayKey)) {
            dayKey = day;
            used = 0;
        }
        used++;
    }
}
