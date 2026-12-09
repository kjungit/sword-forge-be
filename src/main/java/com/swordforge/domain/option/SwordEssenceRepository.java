package com.swordforge.domain.option;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SwordEssenceRepository extends JpaRepository<SwordEssenceEntity, String> {

    List<SwordEssenceEntity> findByUserIdOrderByCreatedAt(String userId);
}
