package com.qms.module.lms.security;

import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets a trainee read their own enrollment. Referenced from
 * {@code EnrollmentController} as {@code @enrollmentOwnerChecker.check(#id, authentication)};
 * the bean was missing, so the rule threw for every non-manager (HTTP 500)
 * and trainees could not open their own compliance form.
 */
@Component("enrollmentOwnerChecker")
@RequiredArgsConstructor
public class EnrollmentOwnerChecker {

    private final EnrollmentRepository enrollmentRepository;
    private final OrgSecurityService orgSecurity;

    @Transactional(readOnly = true)
    public boolean check(Long enrollmentId, Authentication authentication) {
        if (enrollmentId == null || authentication == null || !authentication.isAuthenticated()) return false;
        return orgSecurity.currentUser()
                .flatMap(me -> enrollmentRepository.findById(enrollmentId)
                        .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                        .map(e -> me.getId().equals(e.getUserId())))
                .orElse(false);
    }
}
