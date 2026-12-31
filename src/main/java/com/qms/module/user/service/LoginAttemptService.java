package com.qms.module.user.service;

import com.qms.module.user.entity.PasswordPolicy;
import com.qms.module.user.repository.PasswordPolicyRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Counts wrong passwords and locks the account. Runs in its own transaction:
 * the login that failed is rolled back, and the count must survive that.
 * How many tries and how long comes from the password policy in force (Admin,
 * Policies); the server settings only apply while there is no policy.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {

    private final UserRepository userRepository;
    private final PasswordPolicyRepository policies;

    @Value("${app.security.max-failed-attempts:5}")
    private int maxFailedAttempts;

    @Value("${app.security.lock-duration-minutes:30}")
    private int lockDurationMinutes;

    /** @return true when the account is locked after this attempt. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordFailure(String usernameOrEmail) {
        var policy = policies.findActivePolicy(LocalDate.now());
        int limit = policy.map(PasswordPolicy::getNumberOfLoginAttempts).orElse(maxFailedAttempts);
        int minutes = policy.map(PasswordPolicy::getLockoutMinutes).orElse(lockDurationMinutes);
        return userRepository.findByUsernameOrEmail(usernameOrEmail).map(user -> {
            // An expired lock starts a fresh count, otherwise one more wrong
            // password would lock the account again straight away.
            boolean lockExpired = user.getLockedUntil() != null && !user.isAccountLocked();
            int before = user.getFailedLoginAttempts() == null || lockExpired ? 0 : user.getFailedLoginAttempts();
            int attempts = before + 1;
            user.setFailedLoginAttempts(attempts);
            if (lockExpired) user.setLockedUntil(null);
            if (attempts >= limit) {
                user.setLockedUntil(LocalDateTime.now().plusMinutes(minutes));
                log.warn("Account '{}' locked until {} after {} failed attempts",
                        user.getUsername(), user.getLockedUntil(), attempts);
            }
            userRepository.save(user);
            return user.isAccountLocked();
        }).orElse(false);
    }
}
