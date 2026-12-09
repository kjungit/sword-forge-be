package com.swordforge.domain.form;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FormRollLogRepository extends JpaRepository<FormRollLogEntity, String> {

    List<FormRollLogEntity> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);
}
