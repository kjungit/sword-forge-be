package com.swordforge.web.api;

import com.swordforge.application.shop.WeaponPurchaseService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.WeaponPurchaseRequest;
import com.swordforge.web.dto.WeaponPurchaseResponse;
import com.swordforge.web.dto.WeaponSaleRequest;
import com.swordforge.web.dto.WeaponSaleResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/shop")
public class ShopApiController {

    private final WeaponPurchaseService weaponPurchaseService;
    private final RequestUserGuard requestUserGuard;

    public ShopApiController(WeaponPurchaseService weaponPurchaseService, RequestUserGuard requestUserGuard) {
        this.weaponPurchaseService = weaponPurchaseService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping("/preview/{weaponId}")
    public ApiResponse<WeaponPurchaseService.PurchasePreview> preview(
            @PathVariable String weaponId,
            @RequestParam(required = false) String userId
    ) {
        if (userId != null && !userId.isBlank()) {
            requestUserGuard.requireSelfOrAdmin(userId);
            return ApiResponse.ok(weaponPurchaseService.preview(userId, weaponId));
        }
        return ApiResponse.ok(weaponPurchaseService.preview(weaponId));
    }

    @GetMapping("/sell-preview/{weaponId}")
    public ApiResponse<WeaponPurchaseService.SalePreview> salePreview(
            @PathVariable String weaponId,
            @RequestParam(required = false) String userId,
            @RequestParam(defaultValue = "1") int amount
    ) {
        if (userId != null && !userId.isBlank()) {
            requestUserGuard.requireSelfOrAdmin(userId);
        }
        return ApiResponse.ok(weaponPurchaseService.salePreview(userId, weaponId, amount));
    }

    @PostMapping("/purchase")
    public ApiResponse<WeaponPurchaseResponse> purchase(@Valid @RequestBody WeaponPurchaseRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(WeaponPurchaseResponse.from(
                weaponPurchaseService.purchase(request.userId(), request.weaponId(), request.form())
        ));
    }

    @PostMapping("/sell")
    public ApiResponse<WeaponSaleResponse> sell(@Valid @RequestBody WeaponSaleRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        if (request.instanceIds() != null && !request.instanceIds().isEmpty()) {
            return ApiResponse.ok(WeaponSaleResponse.from(
                    weaponPurchaseService.sellInstances(request.userId(), request.instanceIds())
            ));
        }
        if (request.weaponId() == null || request.weaponId().isBlank()) {
            throw new IllegalArgumentException("instanceIds or weaponId is required");
        }
        int amount = request.amount() == null ? 1 : request.amount();
        return ApiResponse.ok(WeaponSaleResponse.from(
                weaponPurchaseService.sell(request.userId(), request.weaponId(), amount)
        ));
    }
}
