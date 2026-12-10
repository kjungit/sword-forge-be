package com.swordforge.web.api;

import com.swordforge.application.idle.IdleIncomeService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.IdleClaimRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/idle")
public class IdleApiController {

    private final IdleIncomeService idleIncomeService;
    private final RequestUserGuard requestUserGuard;

    public IdleApiController(IdleIncomeService idleIncomeService, RequestUserGuard requestUserGuard) {
        this.idleIncomeService = idleIncomeService;
        this.requestUserGuard = requestUserGuard;
    }

    /** 사냥터 8곳: unlocks, the chosen one, recommended attack, gold bonus and this sword's material speed. */
    @org.springframework.web.bind.annotation.GetMapping("/grounds")
    public ApiResponse<java.util.List<com.swordforge.application.idle.HuntingGroundService.GroundStatus>> grounds(
            @org.springframework.web.bind.annotation.RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(idleIncomeService.grounds(userId));
    }

    /** Moves to another hunting ground; the idle time so far is paid in the old one (the result). */
    @PostMapping("/region")
    public ApiResponse<IdleIncomeService.IdleClaimResult> region(@Valid @RequestBody com.swordforge.web.dto.IdleRegionRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(idleIncomeService.selectRegion(request.userId(), request.region()));
    }

    @PostMapping("/claim")
    public ApiResponse<IdleIncomeService.IdleClaimResult> claim(@Valid @RequestBody IdleClaimRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(idleIncomeService.claim(request.userId()));
    }
}
