package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

/** One of: weaponId + form (a cell), milestoneId (e.g. jade_50), or neither for every waiting reward. */
public record CodexClaimRequest(
        @NotBlank String userId,
        String weaponId,
        String form,
        String milestoneId
) {
}
