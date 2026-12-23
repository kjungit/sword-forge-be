package com.swordforge.application.weapon;

import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.save.StorageState;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sword storage capacity (draft numbers):
 * <ul>
 *   <li>Base {@value #BASE_CAPACITY}.</li>
 *   <li>Rewarded ads, cumulative: {@value #AD_TIER_1_ADS} ads → {@value #AD_TIER_1_CAPACITY},
 *       {@value #AD_TIER_2_ADS} ads → {@value #AD_TIER_2_CAPACITY}.</li>
 *   <li>Mission/codex bonus slots add on top, but the free path stops at {@value #FREE_MAX_CAPACITY}.</li>
 *   <li>The paid expansion sets {@value #MAX_CAPACITY}, the hard maximum.</li>
 * </ul>
 * Ad and purchase counts must come from verified sources (ad network server callbacks, store receipts);
 * there is no player-facing endpoint for them until those integrations exist.
 */
@Service
public class StorageCapacityService {

    public static final int BASE_CAPACITY = 30;
    public static final int AD_TIER_1_ADS = 10;
    public static final int AD_TIER_1_CAPACITY = 60;
    public static final int AD_TIER_2_ADS = 30;
    public static final int AD_TIER_2_CAPACITY = 100;
    public static final int FREE_MAX_CAPACITY = 100;
    public static final int MAX_CAPACITY = 200;

    private final PlayerSaveService playerSaveService;

    public StorageCapacityService(PlayerSaveService playerSaveService) {
        this.playerSaveService = playerSaveService;
    }

    public static int capacityOf(StorageState state) {
        StorageState storage = state == null ? StorageState.EMPTY : state;
        if (storage.purchased()) {
            return MAX_CAPACITY;
        }
        int adTier = storage.adsWatched() >= AD_TIER_2_ADS ? AD_TIER_2_CAPACITY
                : storage.adsWatched() >= AD_TIER_1_ADS ? AD_TIER_1_CAPACITY
                : BASE_CAPACITY;
        return Math.min(FREE_MAX_CAPACITY, adTier + storage.bonusSlots());
    }

    /** Ads still needed for the next ad milestone, or 0 when no ad milestone is left. */
    public static int adsToNextTier(StorageState state) {
        int ads = state == null ? 0 : state.adsWatched();
        if (ads < AD_TIER_1_ADS) {
            return AD_TIER_1_ADS - ads;
        }
        if (ads < AD_TIER_2_ADS) {
            return AD_TIER_2_ADS - ads;
        }
        return 0;
    }

    @Transactional
    public PlayerSaveData recordAdWatched(String userId) {
        return playerSaveService.mutate(userId, save ->
                save.withStorage(save.storage().withAdsWatched(save.storage().adsWatched() + 1)));
    }

    @Transactional
    public PlayerSaveData grantBonusSlots(String userId, int slots) {
        if (slots <= 0) {
            throw new IllegalArgumentException("bonus slots must be positive");
        }
        return playerSaveService.mutate(userId, save ->
                save.withStorage(save.storage().withBonusSlots(save.storage().bonusSlots() + slots)));
    }

    @Transactional
    public PlayerSaveData applyPurchase(String userId) {
        return playerSaveService.mutate(userId, save -> save.withStorage(save.storage().withPurchased(true)));
    }

    /** Admin/QA: set the storage state directly. */
    @Transactional
    public PlayerSaveData set(String userId, StorageState state) {
        return playerSaveService.mutate(userId, save -> save.withStorage(state));
    }
}
