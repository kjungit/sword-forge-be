package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** Evolve the equipped sword. Without materialInstanceIds the server picks material swords lowest stage first. */
public record EvolutionAttemptRequest(
        @NotBlank String userId,
        List<Long> materialInstanceIds
) {
}
