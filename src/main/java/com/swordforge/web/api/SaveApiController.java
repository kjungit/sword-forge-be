package com.swordforge.web.api;

import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.SaveDataResponse;
import com.swordforge.web.dto.SaveUpsertRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/saves")
public class SaveApiController {

    private final PlayerSaveService playerSaveService;
    private final RequestUserGuard requestUserGuard;
    private final com.swordforge.application.weapon.StorageCapacityService storageCapacityService;

    public SaveApiController(
            PlayerSaveService playerSaveService,
            RequestUserGuard requestUserGuard,
            com.swordforge.application.weapon.StorageCapacityService storageCapacityService
    ) {
        this.playerSaveService = playerSaveService;
        this.requestUserGuard = requestUserGuard;
        this.storageCapacityService = storageCapacityService;
    }

    @GetMapping("/{userId}")
    public ApiResponse<SaveDataResponse> findByUserId(@PathVariable String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(SaveDataResponse.from(playerSaveService.getOrCreate(userId)));
    }

    /** Admin/QA: set storage expansions. Players get them from verified ads, rewards and purchases. */
    @PutMapping("/{userId}/storage")
    public ApiResponse<SaveDataResponse> setStorage(
            @PathVariable String userId,
            @RequestBody com.swordforge.domain.save.StorageState request
    ) {
        requestUserGuard.requireAdmin();
        return ApiResponse.ok(SaveDataResponse.from(storageCapacityService.set(userId, request)));
    }

    @PutMapping("/{userId}")
    public ApiResponse<SaveDataResponse> upsert(
            @PathVariable String userId,
            @Valid @RequestBody SaveUpsertRequest request
    ) {
        requestUserGuard.requireAdmin();
        if (request.weapons() != null && !request.weapons().isEmpty()) {
            return ApiResponse.ok(SaveDataResponse.from(playerSaveService.upsert(
                    new com.swordforge.domain.save.PlayerSaveData(
                            userId,
                            request.equippedInstanceId() == null ? 0L : request.equippedInstanceId(),
                            request.weapons(),
                            request.nextInstanceId() == null ? 1L : request.nextInstanceId(),
                            request.unlockedLineages(),
                            request.materials(),
                            request.specialItems(),
                            request.unlockedWeaponShop(),
                            request.discoveredWeaponIds(),
                            request.highestReachedWeaponId(),
                            request.pityStacks() == null ? java.util.Map.of() : request.pityStacks(),
                            java.time.Instant.now(),
                            null
                    )
            )));
        }
        return ApiResponse.ok(SaveDataResponse.from(playerSaveService.upsert(
                new com.swordforge.domain.save.PlayerSaveData(
                        userId,
                        request.currentWeaponId(),
                        request.materials(),
                        request.specialItems(),
                        request.weaponInventory() == null ? java.util.Map.of() : request.weaponInventory(),
                        request.lockedWeaponIds() == null ? java.util.List.of() : request.lockedWeaponIds(),
                        java.util.List.of(),
                        request.unlockedWeaponShop(),
                        request.discoveredWeaponIds(),
                        request.highestReachedWeaponId(),
                        request.pityStacks() == null ? java.util.Map.of() : request.pityStacks(),
                        java.time.Instant.now()
                )
        )));
    }
}
