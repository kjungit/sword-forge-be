package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record LineageUnlockRequest(
        @NotBlank String userId,
        @NotBlank String lineage
) {
}
