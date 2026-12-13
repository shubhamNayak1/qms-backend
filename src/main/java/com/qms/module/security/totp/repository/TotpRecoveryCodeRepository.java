package com.qms.module.security.totp.repository;

import com.qms.module.security.totp.entity.TotpRecoveryCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TotpRecoveryCodeRepository extends JpaRepository<TotpRecoveryCode, Long> {
    List<TotpRecoveryCode> findAllByCredentialIdAndIsDeletedFalseOrderByCreatedAtAsc(Long credentialId);
}
