package com.swordforge.domain.weapon;

import java.util.List;

/**
 * Weapon id rules.
 * <ul>
 *   <li>Weapon id: {@code {lineage}_{grade}_{stage}}, e.g. {@code jade_rare_04}. 81 swords.</li>
 *   <li>Slot id: {@code {grade}_{stage}}, e.g. {@code rare_04}. Balance tables are keyed by slot.</li>
 *   <li>Legacy ids without a lineage ({@code normal_03}) are read as the jade lineage.</li>
 * </ul>
 */
public final class WeaponIds {

    public static final String JADE = "jade";
    public static final String EMBER = "ember";
    public static final String THUNDER = "thunder";
    public static final List<String> LINEAGES = List.of(JADE, EMBER, THUNDER);
    public static final String DEFAULT_LINEAGE = JADE;
    public static final String STARTER_SLOT = "normal_01";

    private WeaponIds() {
    }

    public static boolean hasLineage(String id) {
        if (id == null) {
            return false;
        }
        for (String lineage : LINEAGES) {
            if (id.startsWith(lineage + "_")) {
                return true;
            }
        }
        return false;
    }

    /** Adds the default lineage to a legacy id. Ids that already carry a lineage are returned unchanged. */
    public static String normalize(String id) {
        if (id == null || id.isBlank()) {
            return id;
        }
        return hasLineage(id) ? id : DEFAULT_LINEAGE + "_" + id;
    }

    public static String slotOf(String id) {
        if (id == null) {
            return null;
        }
        return hasLineage(id) ? id.substring(id.indexOf('_') + 1) : id;
    }

    public static String lineageOf(String id) {
        return hasLineage(id) ? id.substring(0, id.indexOf('_')) : DEFAULT_LINEAGE;
    }

    public static String of(String lineage, String slotId) {
        return lineage + "_" + slotId;
    }

    public static String starterOf(String lineage) {
        return of(lineage, STARTER_SLOT);
    }

    public static boolean isLineage(String value) {
        return value != null && LINEAGES.contains(value);
    }
}
