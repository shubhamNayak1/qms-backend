package com.qms.module.lms.security;

import com.qms.module.lms.entity.Enrollment;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;

/** Whose training is it? Used in the access rules of the training endpoints. */
@Component("enrollmentOwnerChecker")
@RequiredArgsConstructor
public class EnrollmentOwnerChecker {

    private static final Set<String> STAFF = Set.of("SUPER_ADMIN", "TRAINING_MANAGER", "QA_MANAGER",
            "MANAGER", "AUDITOR", "HR", "HR_MANAGER", "COORDINATOR", "TRAINER");

    private final EnrollmentRepository enrollmentRepository;
    private final com.qms.module.lms.repository.TrainingCertificateRepository certificates;
    private final OrgSecurityService orgSecurity;
    private final UserRepository users;

    /** The trainee alone: nobody reads, answers or signs a training for someone else. */
    @Transactional(readOnly = true)
    public boolean check(Long enrollmentId, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) return false;
        return traineeOf(enrollmentId).flatMap(t -> orgSecurity.currentUser().map(me -> me.getId().equals(t))).orElse(false);
    }

    /** The trainee, the training staff, and the head of the trainee's department. */
    @Transactional(readOnly = true)
    public boolean mayRead(Long enrollmentId) {
        // An unknown number is let through, so it is answered as not found.
        return traineeOf(enrollmentId).map(this::mayReadUser).orElse(true);
    }

    @Transactional(readOnly = true)
    public boolean mayReadCertificate(Long id) {
        return certificates.findById(id).map(c -> mayReadUser(c.getUserId())).orElse(true);
    }

    @Transactional(readOnly = true)
    public boolean mayReadUser(Long userId) {
        User me = orgSecurity.currentUser().orElse(null);
        if (me == null) return false;
        return me.getId().equals(userId) || isStaff(me)
                || users.findById(userId).map(User::getDepartmentId).filter(orgSecurity::isCurrentUserHodOf).isPresent();
    }

    private boolean isStaff(User me) {
        return orgSecurity.isUserQaHead(me) || me.getRoles().stream().map(Role::getName).anyMatch(STAFF::contains);
    }

    private Optional<Long> traineeOf(Long enrollmentId) {
        return enrollmentId == null ? Optional.empty()
                : enrollmentRepository.findByIdAndIsDeletedFalse(enrollmentId).map(Enrollment::getUserId);
    }
}
