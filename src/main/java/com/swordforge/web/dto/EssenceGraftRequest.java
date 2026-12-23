package com.swordforge.web.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** line: the option line to replace, needed only when the sword has no free line. */
public record EssenceGraftRequest(
        @NotBlank String userId,
        @NotBlank String essenceId,
        @NotNull Long instanceId,
        @Min(0) Integer line
) {
}
