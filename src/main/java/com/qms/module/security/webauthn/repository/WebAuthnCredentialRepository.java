package com.qms.module.security.webauthn.repository;

import com.qms.module.security.webauthn.entity.WebAuthnCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WebAuthnCredentialRepository extends JpaRepository<WebAuthnCredential, Long> {
    List<WebAuthnCredential> findAllByUserIdAndIsDeletedFalseAndDisabledFalse(Long userId);
    List<WebAuthnCredential> findAllByUserIdAndIsDeletedFalse(Long userId);
    Optional<WebAuthnCredential> findByCredentialIdAndIsDeletedFalse(String credentialId);
}
