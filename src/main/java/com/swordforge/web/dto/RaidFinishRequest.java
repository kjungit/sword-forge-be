package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** taps: weak point tap times in ms from the battle start; the server keeps one per window. */
public record RaidFinishRequest(
        @NotBlank String userId,
        @NotBlank String sessionId,
        @Size(max = 200) List<Long> taps
) {
}
