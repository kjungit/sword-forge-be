package com.swordforge.domain.form;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Account-wide form pity: rare+ rolls since the last grand-or-better, epic+ rolls since the last relic. */
@Entity
@Table(name = "form_pity_states")
public class FormPityEntity {

    @Id
    @Column(name = "user_id", nullable = false, length = 128)
    private String userId;

    @Column(name = "since_grand", nullable = false)
    private int sinceGrand;

    @Column(name = "since_relic", nullable = false)
    private int sinceRelic;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected FormPityEntity() {
    }

    public FormPityEntity(String userId) {
        this.userId = userId;
    }

    public String getUserId() { return userId; }
    public int getSinceGrand() { return sinceGrand; }
    public int getSinceRelic() { return sinceRelic; }
    public void setSinceGrand(int value) { this.sinceGrand = value; }
    public void setSinceRelic(int value) { this.sinceRelic = value; }
}
