package com.qms.module.user.service;

import com.qms.module.user.entity.PasswordPolicy;
import com.qms.module.user.entity.User;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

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

    /** Wrong tries for names nobody has, so that a name's existence doesn't show. Bounded. */
    private final Map<String, Integer> unknownNames = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Integer> oldest) { return size() > 10_000; }
    });

    private static String key(String name) { return name == null ? "" : name.trim().toLowerCase(Locale.ROOT); }

    /** Wrong sign-ins in a row for this name; 0 while it is locked, and an expired lock starts a fresh count. */
    @Transactional(readOnly = true)
    public int failuresOf(String usernameOrEmail) {
        return userRepository.findByUsernameOrEmail(usernameOrEmail).map(u -> u.isAccountLocked() ? 0 : countOf(u))
                .orElseGet(() -> unknownNames.getOrDefault(key(usernameOrEmail), 0));
    }

    private static int countOf(User user) {
        boolean lockExpired = user.getLockedUntil() != null && !user.isAccountLocked();
        return user.getFailedLoginAttempts() == null || lockExpired ? 0 : user.getFailedLoginAttempts();
    }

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
            int attempts = countOf(user) + 1;
            user.setFailedLoginAttempts(attempts);
            if (lockExpired) user.setLockedUntil(null);
            if (attempts >= limit) {
                user.setLockedUntil(LocalDateTime.now().plusMinutes(minutes));
                log.warn("Account '{}' locked until {} after {} failed attempts",
                        user.getUsername(), user.getLockedUntil(), attempts);
            }
            userRepository.save(user);
            return user.isAccountLocked();
        }).orElseGet(() -> {
            unknownNames.merge(key(usernameOrEmail), 1, Integer::sum);
            return false;
        });
    }
}
