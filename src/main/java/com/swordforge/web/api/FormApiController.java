package com.swordforge.web.api;

import com.swordforge.application.form.FormService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.common.security.RequestUserGuard;
import com.swordforge.domain.form.FormCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Sword forms (plan/02): the public chance table, the player's pity counters and recent rolls. */
@RestController
@RequestMapping("/api/v1/forms")
public class FormApiController {

    private final FormService formService;
    private final RequestUserGuard requestUserGuard;

    public FormApiController(FormService formService, RequestUserGuard requestUserGuard) {
        this.formService = formService;
        this.requestUserGuard = requestUserGuard;
    }

    @GetMapping
    public ApiResponse<FormCatalog> catalog() {
        return ApiResponse.ok(formService.catalog());
    }

    @GetMapping("/pity")
    public ApiResponse<FormService.PityStatus> pity(@RequestParam String userId) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(formService.pity(userId));
    }

    @GetMapping("/history")
    public ApiResponse<List<Roll>> history(@RequestParam String userId, @RequestParam(defaultValue = "30") int limit) {
        requestUserGuard.requireSelfOrAdmin(userId);
        return ApiResponse.ok(formService.history(userId, limit).stream()
                .map(r -> new Roll(r.getWeaponId(), r.getForm(), r.getSource(), r.isPity(), r.getCreatedAt().toString()))
                .toList());
    }

    public record Roll(String weaponId, String form, String source, boolean pity, String createdAt) {
    }
}
