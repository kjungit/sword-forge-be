package com.swordforge.web.api;

import com.swordforge.application.lineage.LineageService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.LineageUnlockRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Sword lineages: which are open for the player, and unlocking with a seed. */
@RestController
@RequestMapping("/api/v1/lineages")
public class LineageApiController {

    private final LineageService lineageService;
    private final RequestUserGuard requestUserGuard;

    public LineageApiController(LineageService lineageService, RequestUserGuard requestUserGuard) {
        this.lineageService = lineageService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<List<LineageService.LineageStatus>> status(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(lineageService.status(userId));
    }

    @PostMapping("/unlock")
    public ApiResponse<LineageService.UnlockResult> unlock(@Valid @RequestBody LineageUnlockRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        return ApiResponse.ok(lineageService.unlock(request.userId(), request.lineage()));
    }
}
