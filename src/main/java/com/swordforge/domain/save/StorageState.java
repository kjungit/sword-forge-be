package com.swordforge.domain.save;

/**
 * What a player has unlocked for sword storage. The capacity itself is computed by
 * {@code StorageCapacityService} so the rule lives in one place.
 *
 * @param adsWatched cumulative rewarded ads counted toward storage milestones
 * @param bonusSlots slots granted by missions or codex rewards
 * @param purchased  the paid storage expansion was bought
 */
public record StorageState(int adsWatched, int bonusSlots, boolean purchased) {

    public static final StorageState EMPTY = new StorageState(0, 0, false);

    public StorageState {
        adsWatched = Math.max(0, adsWatched);
        bonusSlots = Math.max(0, bonusSlots);
    }

    public StorageState withAdsWatched(int value) {
        return new StorageState(value, bonusSlots, purchased);
    }

    public StorageState withBonusSlots(int value) {
        return new StorageState(adsWatched, value, purchased);
    }

    public StorageState withPurchased(boolean value) {
        return new StorageState(adsWatched, bonusSlots, value);
    }
}
