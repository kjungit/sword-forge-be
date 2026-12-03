package com.swordforge.domain.minigame;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MinigameSessionRepository extends JpaRepository<MinigameSessionEntity, String> {
}
