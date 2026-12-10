package com.swordforge.web.api;

import com.swordforge.application.weapon.WeaponCatalogService;
import com.swordforge.application.weapon.WeaponDismantleService;
import com.swordforge.application.weapon.WeaponInventoryService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.SaveDataResponse;
import com.swordforge.web.dto.WeaponDismantleRequest;
import com.swordforge.web.dto.WeaponEquipRequest;
import com.swordforge.web.dto.WeaponLockRequest;
import com.swordforge.web.dto.WeaponRestartRequest;
import com.swordforge.web.dto.WeaponResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/weapons")
public class WeaponApiController {

    private final WeaponCatalogService weaponCatalogService;
    private final WeaponInventoryService weaponInventoryService;
    private final WeaponDismantleService weaponDismantleService;
    private final RequestUserGuard requestUserGuard;

    public WeaponApiController(
            WeaponCatalogService weaponCatalogService,
            WeaponInventoryService weaponInventoryService,
            WeaponDismantleService weaponDismantleService,
            RequestUserGuard requestUserGuard
    ) {
        this.weaponCatalogService = weaponCatalogService;
        this.weaponInventoryService = weaponInventoryService;
        this.weaponDismantleService = weaponDismantleService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<List<WeaponResponse>> findAll() {
        return ApiResponse.ok(weaponCatalogService.findAll().stream()
                .map(WeaponResponse::from)
                .toList());
    }

    @GetMapping("/{weaponId}")
    public ApiResponse<WeaponResponse> findById(@PathVariable String weaponId) {
        return ApiResponse.ok(WeaponResponse.from(weaponCatalogService.findById(weaponId)));
    }

    @PostMapping("/equip")
    public ApiResponse<SaveDataResponse> equip(@Valid @RequestBody WeaponEquipRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SaveDataResponse.from(request.instanceId() != null
                ? weaponInventoryService.equip(request.userId(), request.instanceId())
                : weaponInventoryService.equip(request.userId(), requireWeaponId(request.weaponId()))
        ));
    }

    @PostMapping("/lock")
    public ApiResponse<SaveDataResponse> lock(@Valid @RequestBody WeaponLockRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SaveDataResponse.from(request.instanceId() != null
                ? weaponInventoryService.lock(request.userId(), request.instanceId())
                : weaponInventoryService.setLockedByWeaponId(request.userId(), requireWeaponId(request.weaponId()), true)
        ));
    }

    @PostMapping("/unlock")
    public ApiResponse<SaveDataResponse> unlock(@Valid @RequestBody WeaponLockRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SaveDataResponse.from(request.instanceId() != null
                ? weaponInventoryService.unlock(request.userId(), request.instanceId())
                : weaponInventoryService.setLockedByWeaponId(request.userId(), requireWeaponId(request.weaponId()), false)
        ));
    }

    @PostMapping("/restart")
    public ApiResponse<SaveDataResponse> restart(@Valid @RequestBody WeaponRestartRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SaveDataResponse.from(
                weaponInventoryService.restart(request.userId(), request.lineage())
        ));
    }

    @GetMapping("/dismantle-preview/{weaponId}")
    public ApiResponse<WeaponDismantleService.DismantlePreview> dismantlePreview(
            @PathVariable String weaponId,
            @RequestParam(defaultValue = "1") int amount
    ) {
        return ApiResponse.ok(weaponDismantleService.preview(weaponId, amount));
    }

    @PostMapping("/dismantle")
    public ApiResponse<WeaponDismantleService.DismantleResult> dismantle(@Valid @RequestBody WeaponDismantleRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        if (request.instanceIds() != null && !request.instanceIds().isEmpty()) {
            return ApiResponse.ok(weaponDismantleService.dismantleInstances(request.userId(), request.instanceIds()));
        }
        return ApiResponse.ok(weaponDismantleService.dismantle(request.userId(), request.weapons()));
    }

    private static String requireWeaponId(String weaponId) {
        if (weaponId == null || weaponId.isBlank()) {
            throw new IllegalArgumentException("instanceId or weaponId is required");
        }
        return weaponId;
    }
}
