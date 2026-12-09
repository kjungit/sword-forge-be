package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record OptionSwordRequest(
        @NotBlank String userId,
        @NotNull Long instanceId
) {
}
