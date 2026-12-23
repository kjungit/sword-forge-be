package com.swordforge.domain.mission;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.LocalDate;

/** Attendance: days claimed in all (the 7-day reward cycle repeats) and the last game day claimed. */
@Entity
@Table(name = "attendance_states")
public class AttendanceEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "days", nullable = false)
    private int days;

    @Column(name = "last_day")
    private LocalDate lastDay;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected AttendanceEntity() {
    }

    public AttendanceEntity(String userId) {
        this.userId = userId;
    }

    public int getDays() { return days; }
    public LocalDate getLastDay() { return lastDay; }

    public void claim(LocalDate day) {
        days++;
        lastDay = day;
    }
}
