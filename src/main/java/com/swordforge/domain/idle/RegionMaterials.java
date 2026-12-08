package com.swordforge.domain.idle;

import java.util.List;

/** Main material of each hunting region (plan/03 얻는 곳, plan/04 사냥터). Index = region − 1. */
public final class RegionMaterials {

    public static final List<String> BY_REGION = List.of(
            "cracked_iron_piece", "cold_ember_powder", "blue_black_jade_fragment", "grudge_iron_dust",
            "cracked_soul_stone", "abyss_trace", "sealed_stardust", "cataclysm_remnant");

    private RegionMaterials() {
    }

    /** The region's material; regions past the last use the last one. */
    public static String of(int region) {
        return BY_REGION.get(Math.max(1, Math.min(BY_REGION.size(), region)) - 1);
    }
}
