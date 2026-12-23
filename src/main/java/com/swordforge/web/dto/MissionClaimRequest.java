package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record MissionClaimRequest(@NotBlank String userId, @NotBlank String missionId) {
}
