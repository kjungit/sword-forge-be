package com.swordforge.domain.weapon;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One owned sword.
 *
 * @param instanceId unique within the player, never reused
 * @param weaponId   lineage weapon id, e.g. jade_rare_04
 * @param form       base, refined, grand or relic (always base until form rolls are added)
 * @param options    option lines (empty until the option system is added)
 * @param locked     cannot be sold, dismantled or used as material
 * @param starter    the lineage starter sword; one per unlocked lineage, never consumed
 * @param source     starter, enhance_remnant, evolution, exchange, floor, migration
 */
public record WeaponInstance(
        long instanceId,
        String weaponId,
        String form,
        List<Map<String, Object>> options,
        boolean locked,
        boolean starter,
        Instant acquiredAt,
        String source
) {
    public static final String FORM_BASE = "base";

    public WeaponInstance {
        form = form == null || form.isBlank() ? FORM_BASE : form;
        options = options == null ? List.of() : List.copyOf(options);
    }

    public static WeaponInstance create(long instanceId, String weaponId, String source) {
        return new WeaponInstance(instanceId, weaponId, FORM_BASE, List.of(), false, false, Instant.now(), source);
    }

    public WeaponInstance withWeaponId(String value) {
        return new WeaponInstance(instanceId, value, form, options, locked, starter, acquiredAt, source);
    }

    public WeaponInstance withForm(String value) {
        return new WeaponInstance(instanceId, weaponId, value, options, locked, starter, acquiredAt, source);
    }

    public WeaponInstance withLocked(boolean value) {
        return new WeaponInstance(instanceId, weaponId, form, options, value, starter, acquiredAt, source);
    }

    public WeaponInstance withStarter(boolean value) {
        return new WeaponInstance(instanceId, weaponId, form, options, locked, value, acquiredAt, source);
    }

    public WeaponInstance withOptions(List<Map<String, Object>> value) {
        return new WeaponInstance(instanceId, weaponId, form, value, locked, starter, acquiredAt, source);
    }
}
