package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record FacilityUpgradeRequest(@NotBlank String userId, @NotBlank String facilityId) {
}
