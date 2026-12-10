package com.swordforge.web.api;

import com.swordforge.application.codex.CodexService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.web.dto.CodexClaimRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 도감 (plan/02): progress, waiting rewards and claiming. */
@RestController
@RequestMapping("/api/v1/codex")
public class CodexApiController {

    private final CodexService codexService;
    private final RequestUserGuard requestUserGuard;

    public CodexApiController(CodexService codexService, RequestUserGuard requestUserGuard) {
        this.codexService = codexService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<CodexService.CodexStatus> status(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(codexService.status(userId));
    }

    @PostMapping("/claim")
    public ApiResponse<CodexService.Claim> claim(@Valid @RequestBody CodexClaimRequest request) {
        requestUserGuard.requireSelfOrAdmin(request.userId());
        if (request.milestoneId() != null) {
            return ApiResponse.ok(codexService.claimMilestone(request.userId(), request.milestoneId()));
        }
        if (request.weaponId() != null) {
            if (request.form() == null) {
                throw new IllegalArgumentException("form is required with weaponId");
            }
            return ApiResponse.ok(codexService.claimEntry(request.userId(), request.weaponId(), request.form()));
        }
        return ApiResponse.ok(codexService.claimAll(request.userId()));
    }
}
