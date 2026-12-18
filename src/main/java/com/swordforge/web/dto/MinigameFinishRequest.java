package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * Input log of one play. Rows are [t ms] (parry, throw, stack) or [t ms, x, y, down 0/1] (slash), time ascending.
 * clientScore is only compared with the server's score.
 */
public record MinigameFinishRequest(
        @NotBlank String userId,
        @NotBlank String sessionId,
        List<List<Double>> inputs,
        Integer clientScore
) {
}
