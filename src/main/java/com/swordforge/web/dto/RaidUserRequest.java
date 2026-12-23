package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

public record RaidUserRequest(@NotBlank String userId) {
}
