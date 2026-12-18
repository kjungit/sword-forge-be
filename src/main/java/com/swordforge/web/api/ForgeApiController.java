package com.swordforge.web.api;

import com.swordforge.application.forge.FacilityService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.FacilityUpgradeRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 대장간 시설 (plan/05): levels, effects, next cost, upgrade. */
@RestController
@RequestMapping("/api/v1/forge")
public class ForgeApiController {

    private final FacilityService facilityService;
    private final RequestUserGuard requestUserGuard;

    public ForgeApiController(FacilityService facilityService, RequestUserGuard requestUserGuard) {
        this.facilityService = facilityService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<List<FacilityService.FacilityStatus>> status(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(facilityService.status(userId));
    }

    @PostMapping("/upgrade")
    public ApiResponse<FacilityService.FacilityStatus> upgrade(@Valid @RequestBody FacilityUpgradeRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(facilityService.upgrade(request.userId(), request.facilityId()));
    }
}
