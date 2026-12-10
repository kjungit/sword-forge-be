package com.swordforge.domain.raid;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RaidSessionRepository extends JpaRepository<RaidSessionEntity, String> {

    long countByUserIdAndCreatedAtGreaterThanEqual(String userId, java.time.Instant since);
}
