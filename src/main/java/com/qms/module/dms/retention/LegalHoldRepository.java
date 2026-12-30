package com.qms.module.dms.retention;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LegalHoldRepository extends JpaRepository<LegalHold, Long> {
    Optional<LegalHold> findByDocNumberAndLiftedAtIsNull(String docNumber);
}
