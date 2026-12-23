package com.swordforge.web.api;

import com.swordforge.application.raid.RaidService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.domain.raid.RaidCatalog;
import com.swordforge.web.dto.RaidFinishRequest;
import com.swordforge.web.dto.RaidStartRequest;
import com.swordforge.web.dto.RaidUserRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 레이드 (plan/04): the rules, the player's bosses, start → finish, and sweep. */
@RestController
@RequestMapping("/api/v1/raids")
public class RaidApiController {

    private final RaidService raidService;
    private final RequestUserGuard requestUserGuard;

    public RaidApiController(RaidService raidService, RequestUserGuard requestUserGuard) {
        this.raidService = raidService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping("/rules")
    public ApiResponse<RaidCatalog> rules() {
        return ApiResponse.ok(raidService.catalog());
    }

    @GetMapping
    public ApiResponse<RaidService.RaidStatus> status(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(raidService.status(userId));
    }

    @PostMapping("/{bossId}/start")
    public ApiResponse<RaidService.Start> start(@PathVariable String bossId, @Valid @RequestBody RaidStartRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(raidService.start(request.userId(), bossId, request.phaseSwords()));
    }

    @PostMapping("/finish")
    public ApiResponse<RaidService.Finish> finish(@Valid @RequestBody RaidFinishRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(raidService.finish(request.userId(), request.sessionId(), request.taps()));
    }

    @PostMapping("/{bossId}/sweep")
    public ApiResponse<RaidService.Sweep> sweep(@PathVariable String bossId, @Valid @RequestBody RaidUserRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(raidService.sweep(request.userId(), bossId));
    }
}
