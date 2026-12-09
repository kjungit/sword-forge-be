package com.swordforge.domain.codex;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CodexEntryRepository extends JpaRepository<CodexEntryEntity, String> {

    List<CodexEntryEntity> findByUserId(String userId);
}
