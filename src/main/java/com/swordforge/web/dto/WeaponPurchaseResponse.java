package com.swordforge.web.dto;

import com.swordforge.application.shop.WeaponPurchaseService;

import java.util.Map;

public record WeaponPurchaseResponse(
        String userId,
        String weaponId,
        long instanceId,
        Map<String, Integer> cost,
        Map<String, Long> remainingMaterials,
        String equippedWeaponId,
        String form
) {
    public static WeaponPurchaseResponse from(WeaponPurchaseService.PurchaseResult result) {
        return new WeaponPurchaseResponse(
                result.userId(),
                result.weaponId(),
                result.instanceId(),
                result.cost(),
                result.remainingMaterials(),
                result.equippedWeaponId(),
                result.form()
        );
    }
}

