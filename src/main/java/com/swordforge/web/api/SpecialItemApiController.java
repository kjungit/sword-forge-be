package com.swordforge.web.api;

import com.swordforge.application.item.SpecialItemCatalogService;
import com.swordforge.application.item.SpecialItemService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.SaveDataResponse;
import com.swordforge.web.dto.SpecialItemPurchaseResponse;
import com.swordforge.web.dto.SpecialItemResponse;
import com.swordforge.web.dto.SpecialItemUseRequest;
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
@RequestMapping("/api/v1/items")
public class SpecialItemApiController {

    private final SpecialItemCatalogService specialItemCatalogService;
    private final SpecialItemService specialItemService;
    private final RequestUserGuard requestUserGuard;
    private final com.swordforge.application.item.ItemPurchasePriceService itemPurchasePriceService;
    private final com.swordforge.application.save.PlayerSaveService playerSaveService;

    public SpecialItemApiController(
            SpecialItemCatalogService specialItemCatalogService,
            SpecialItemService specialItemService,
            RequestUserGuard requestUserGuard,
            com.swordforge.application.item.ItemPurchasePriceService itemPurchasePriceService,
            com.swordforge.application.save.PlayerSaveService playerSaveService
    ) {
        this.playerSaveService = playerSaveService;
        this.specialItemCatalogService = specialItemCatalogService;
        this.specialItemService = specialItemService;
        this.requestUserGuard = requestUserGuard;
        this.itemPurchasePriceService = itemPurchasePriceService;
    }

    /**
     * The item catalog. With userId the prices are this player's (some follow the equipped sword's enhance cost)
     * and boughtToday counts toward the daily limits.
     */
    @GetMapping
    public ApiResponse<List<SpecialItemResponse>> findAll(@RequestParam(required = false) String userId) {
        String sword = swordOf(userId);
        return ApiResponse.ok(specialItemCatalogService.findAll().stream()
                .map(item -> response(item, sword, userId))
                .toList());
    }

    @GetMapping("/{itemId}")
    public ApiResponse<SpecialItemResponse> findById(@PathVariable String itemId, @RequestParam(required = false) String userId) {
        return ApiResponse.ok(response(specialItemCatalogService.findById(itemId), swordOf(userId), userId));
    }

    private String swordOf(String userId) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        requestUserGuard.requireSelfOrAdmin(userId);
        return playerSaveService.getOrCreate(userId).currentWeaponId();
    }

    private SpecialItemResponse response(com.swordforge.domain.item.SpecialItemDefinition item, String sword, String userId) {
        var price = itemPurchasePriceService.definitionOrNull(item.id());
        Long bought = price != null && price.dailyLimit() != null && sword != null
                ? specialItemService.boughtToday(userId, item.id()) : null;
        return SpecialItemResponse.from(item, itemPurchasePriceService.priceOrNull(item.id(), sword),
                price == null ? null : price.enhanceCostMultiplier(), price == null ? null : price.dailyLimit(), bought);
    }

    @PostMapping("/grant")
    public ApiResponse<SaveDataResponse> grant(@Valid @RequestBody SpecialItemUseRequest request) {
        requestUserGuard.requireAdmin();
        return ApiResponse.ok(SaveDataResponse.from(
                specialItemService.grant(request.userId(), request.itemId(), request.amount())
        ));
    }

    @PostMapping("/consume")
    public ApiResponse<SaveDataResponse> consume(@Valid @RequestBody SpecialItemUseRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SaveDataResponse.from(
                specialItemService.consume(request.userId(), request.itemId(), request.amount())
        ));
    }

    @PostMapping("/purchase")
    public ApiResponse<SpecialItemPurchaseResponse> purchase(@Valid @RequestBody SpecialItemUseRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(SpecialItemPurchaseResponse.from(
                specialItemService.purchase(request.userId(), request.itemId(), request.amount())
        ));
    }
}
