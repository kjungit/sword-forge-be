package com.swordforge.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record IdleRegionRequest(
        @NotBlank String userId,
        @NotNull @Min(1) @Max(8) Integer region
) {
}
