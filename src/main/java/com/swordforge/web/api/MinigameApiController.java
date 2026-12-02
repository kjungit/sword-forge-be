package com.swordforge.web.api;

import com.swordforge.application.minigame.MinigameService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.MinigameFinishRequest;
import com.swordforge.web.dto.MinigameStartRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 대장간 수련 minigames (plan/09 5장): slash, parry, throw, stack. */
@RestController
@RequestMapping("/api/v1/minigames")
public class MinigameApiController {

    private final MinigameService minigameService;
    private final RequestUserGuard requestUserGuard;

    public MinigameApiController(MinigameService minigameService, RequestUserGuard requestUserGuard) {
        this.minigameService = minigameService;
        this.requestUserGuard = requestUserGuard;
    }

    @PostMapping("/{gameId}/start")
    public ApiResponse<MinigameService.StartResult> start(
            @PathVariable String gameId,
            @Valid @RequestBody MinigameStartRequest request
    ) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(minigameService.start(request.userId(), gameId));
    }

    @PostMapping("/{gameId}/finish")
    public ApiResponse<MinigameService.FinishResult> finish(
            @PathVariable String gameId,
            @Valid @RequestBody MinigameFinishRequest request
    ) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(minigameService.finish(
                request.userId(), gameId, request.sessionId(), request.inputs(), request.clientScore()));
    }
}
