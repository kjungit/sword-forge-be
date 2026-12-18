package com.swordforge.domain.codex;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CodexMilestoneRepository extends JpaRepository<CodexMilestoneEntity, String> {

    List<CodexMilestoneEntity> findByUserId(String userId);
}
