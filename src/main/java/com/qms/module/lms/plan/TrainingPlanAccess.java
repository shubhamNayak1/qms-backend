package com.qms.module.lms.plan;

import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Who plans training: whoever holds "Edit training", the head of QA and the vendor account during setup. */
@Component("trainingPlanAccess")
@RequiredArgsConstructor
public class TrainingPlanAccess {

    private static final Set<String> PLANNERS = Set.of("LMS_UPDATE", "ROLE_SUPER_ADMIN", "ROLE_TRAINING_MANAGER", "ROLE_QA_MANAGER");

    private final OrgSecurityService org;

    public boolean plan() {
        return org.isCurrentUserQaHead() || SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(a -> PLANNERS.contains(a.getAuthority()));
    }

    public boolean qaHead() { return org.isCurrentUserQaHead(); }

    /** Head of a person's department: speaks for that person's training needs. */
    public boolean heads(Long departmentId) { return departmentId != null && org.isCurrentUserHodOf(departmentId); }

    public User me() { return org.currentUser().orElseThrow(); }
}
