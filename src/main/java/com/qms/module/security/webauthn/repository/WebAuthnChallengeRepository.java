package com.qms.module.security.webauthn.repository;

import com.qms.module.security.webauthn.entity.WebAuthnChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface WebAuthnChallengeRepository extends JpaRepository<WebAuthnChallenge, Long> {
    Optional<WebAuthnChallenge> findByChallengeAndIsDeletedFalse(String challenge);
}
