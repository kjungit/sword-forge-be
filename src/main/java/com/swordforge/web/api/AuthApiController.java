package com.swordforge.web.api;

import com.swordforge.application.auth.AuthService;
import com.swordforge.common.api.ApiResponse;
import com.swordforge.web.dto.AuthRequests;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Player sign-in: guest accounts and tokens. Send the access token as {@code Authorization: Bearer}. */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthApiController {

    private final AuthService authService;

    public AuthApiController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/guest")
    public ApiResponse<AuthService.Tokens> guest(@Valid @RequestBody(required = false) AuthRequests.Guest request) {
        return ApiResponse.ok(authService.guest(request == null ? null : request.deviceId()));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthService.Tokens> refresh(@Valid @RequestBody AuthRequests.Refresh request) {
        return ApiResponse.ok(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@Valid @RequestBody AuthRequests.Refresh request) {
        authService.logout(request.refreshToken());
        return ApiResponse.ok(null);
    }

    /** Google / Apple sign-in linked to the current account; 400 until their client ids are configured. */
    @PostMapping("/link/{provider}")
    public ApiResponse<Void> link(@PathVariable String provider) {
        authService.link(provider);
        return ApiResponse.ok(null);
    }
}
