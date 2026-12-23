package com.swordforge.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/** phaseSwords: for a boss with phases, one sword instance per phase (null or 0 = the equipped sword). */
public record RaidStartRequest(@NotBlank String userId, List<Long> phaseSwords) {
}
