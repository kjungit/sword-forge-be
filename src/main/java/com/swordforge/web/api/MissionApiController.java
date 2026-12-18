package com.swordforge.web.api;

import com.swordforge.application.mission.MissionService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.MissionClaimRequest;
import com.swordforge.web.dto.RaidUserRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 미션·출석: daily and weekly missions, their bonuses, attendance. */
@RestController
@RequestMapping("/api/v1/missions")
public class MissionApiController {

    private final MissionService missionService;
    private final RequestUserGuard requestUserGuard;

    public MissionApiController(MissionService missionService, RequestUserGuard requestUserGuard) {
        this.missionService = missionService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<MissionService.Status> status(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(missionService.status(userId));
    }

    @PostMapping("/claim")
    public ApiResponse<MissionService.Reward> claim(@Valid @RequestBody MissionClaimRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(missionService.claim(request.userId(), request.missionId()));
    }

    @PostMapping("/attendance")
    public ApiResponse<MissionService.Reward> attend(@Valid @RequestBody RaidUserRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(missionService.attend(request.userId()));
    }
}
