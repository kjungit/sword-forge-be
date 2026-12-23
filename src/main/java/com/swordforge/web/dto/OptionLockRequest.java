package com.swordforge.web.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record OptionLockRequest(
        @NotBlank String userId,
        @NotNull Long instanceId,
        @NotNull @Min(0) Integer line,
        @NotNull Boolean locked
) {
}
