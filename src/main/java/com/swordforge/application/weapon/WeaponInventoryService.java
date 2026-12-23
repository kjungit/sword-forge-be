package com.swordforge.application.weapon;

import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.save.PlayerSaveData;
import com.swordforge.domain.weapon.WeaponIds;
import com.swordforge.domain.weapon.WeaponInstance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
public class WeaponInventoryService {

    private final WeaponCatalogService weaponCatalogService;
    private final PlayerSaveService playerSaveService;
    private final WeaponStorageService weaponStorageService;

    @org.springframework.beans.factory.annotation.Autowired
    private com.swordforge.application.form.FormService formService;

    public WeaponInventoryService(
            WeaponCatalogService weaponCatalogService,
            PlayerSaveService playerSaveService,
            WeaponStorageService weaponStorageService
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.playerSaveService = playerSaveService;
        this.weaponStorageService = weaponStorageService;
    }

    @Transactional
    public PlayerSaveData equip(String userId, long instanceId) {
        return playerSaveService.mutate(userId, save -> {
            save.require(instanceId);
            return save.withEquipped(instanceId);
        });
    }

    /** Legacy: equips the highest-id instance of a weapon id. */
    @Transactional
    public PlayerSaveData equip(String userId, String weaponId) {
        return playerSaveService.mutate(userId, save -> save.withEquipped(firstOf(save, weaponId).instanceId()));
    }

    @Transactional
    public PlayerSaveData lock(String userId, long instanceId) {
        return setLocked(userId, instanceId, true);
    }

    @Transactional
    public PlayerSaveData unlock(String userId, long instanceId) {
        return setLocked(userId, instanceId, false);
    }

    /** Legacy: locks or unlocks every instance of a weapon id. */
    @Transactional
    public PlayerSaveData setLockedByWeaponId(String userId, String weaponId, boolean locked) {
        return playerSaveService.mutate(userId, save -> {
            String id = weaponCatalogService.findById(weaponId).id();
            firstOf(save, id);
            PlayerSaveData next = save;
            for (WeaponInstance weapon : save.weapons()) {
                if (weapon.weaponId().equals(id) && !weapon.starter()) {
                    next = weaponStorageService.replace(next, weapon.withLocked(locked));
                }
            }
            return next;
        });
    }

    /** "보관하고 처음부터": the equipped sword stays in storage and the lineage starter is equipped. */
    @Transactional
    public PlayerSaveData restart(String userId, String lineage) {
        // restarting is a roll too (plan/02): the starter gets a new form
        String form = formService.roll(userId, WeaponIds.starterOf(lineage), "restart");
        return playerSaveService.mutate(userId, save -> {
            if (!save.unlockedLineages().contains(lineage)) {
                throw new IllegalArgumentException("lineage is not unlocked: " + lineage);
            }
            String starterId = WeaponIds.starterOf(lineage);
            WeaponInstance starter = save.weapons().stream()
                    .filter(weapon -> weapon.starter() && weapon.weaponId().equals(starterId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("missing starter for " + lineage));
            return weaponStorageService.replace(save, starter.withForm(form)).withEquipped(starter.instanceId());
        });
    }

    private PlayerSaveData setLocked(String userId, long instanceId, boolean locked) {
        return playerSaveService.mutate(userId, save -> {
            WeaponInstance weapon = save.require(instanceId);
            if (weapon.starter() && locked) {
                throw new IllegalArgumentException("starter weapon is always protected");
            }
            return weaponStorageService.replace(save, weapon.withLocked(locked));
        });
    }

    private WeaponInstance firstOf(PlayerSaveData save, String weaponId) {
        String id = weaponCatalogService.findById(weaponId).id();
        List<WeaponInstance> matches = save.weapons().stream()
                .filter(weapon -> weapon.weaponId().equals(id))
                .sorted(Comparator.comparingLong(WeaponInstance::instanceId).reversed())
                .toList();
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("weapon is not owned: " + weaponId);
        }
        return matches.get(0);
    }
}
