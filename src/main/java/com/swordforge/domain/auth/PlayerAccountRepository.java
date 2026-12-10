package com.swordforge.domain.auth;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerAccountRepository extends JpaRepository<PlayerAccountEntity, String> {
}
