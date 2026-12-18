package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record MinigameStartRequest(
        @NotBlank String userId
) {
}
