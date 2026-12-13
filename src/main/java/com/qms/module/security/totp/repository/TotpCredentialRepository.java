package com.qms.module.security.totp.repository;

import com.qms.module.security.totp.entity.TotpCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TotpCredentialRepository extends JpaRepository<TotpCredential, Long> {
    Optional<TotpCredential> findByUserIdAndIsDeletedFalse(Long userId);
}
