package com.swordforge.domain.weapon;

public record WeaponDefinition(
        String id,
        String nameKo,
        String nameEn,
        Grade grade,
        int stage,
        long attackPower,
        double successRate,
        double failRate,
        String failureRewardGroup,
        String nextWeaponId,
        boolean purchaseUnlockRequired,
        String description,
        // Filled by WeaponCatalogService. weapons.json holds the 27 slots, so both are null there.
        String lineage,
        String slotId
) {
}

