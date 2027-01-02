package com.qms.module.user.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.response.PageResponse;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;
import com.qms.module.license.entity.License;
import com.qms.module.license.enums.LicenseStatus;
import com.qms.module.license.repository.LicenseRepository;
import com.qms.module.org.entity.Department;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.dto.request.*;
import com.qms.module.user.dto.response.MeResponse;
import com.qms.module.user.dto.response.UserResponse;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.mapper.UserMapper;
import com.qms.module.user.repository.RoleRepository;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.user.service.PasswordPolicyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.qms.module.user.repository.UserSpecification;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository        userRepository;
    private final com.qms.security.testas.TestAs testAs;
    private final com.qms.security.EffectivePermissions effectivePermissions;
    private final com.qms.module.user.repository.PermissionRepository permissionRepository;
    private final RoleRepository        roleRepository;
    private final UserMapper            userMapper;
    private final PasswordEncoder       passwordEncoder;
    private final AuditValueSerializer  auditSerializer;
    private final PasswordPolicyService passwordPolicyService;
    private final DepartmentRepository  departmentRepository;
    private final LicenseRepository     licenseRepository;
    private final OrgSecurityService    orgSecurityService;
    // Phase 4 Stage 7K — auto-resolve designation string to designation_id so
    // new rows never end up with the string-only split state the backfill fixes.
    private final com.qms.module.org.master.service.DesignationBackfillService designationBackfill;
    // Phase 4 Stage 9A — dedicated Unlock Account action with Part-11 e-sign.
    private final com.qms.module.qms.common.service.EsignatureService esignatureService;
    // Phase 4 Stage 9B — honour the min_username_length admin setting.
    private final com.qms.module.security.settings.service.SecuritySettingsService securitySettings;
    private final com.qms.common.product.Products products;
    private final UserSessionService sessions;

    // ─── Queries ─────────────────────────────────────────────

    public PageResponse<UserResponse> getAll(String search, String department,
                                              Boolean isActive, int page, int size) {
        Specification<User> spec = UserSpecification.filter(search, department, isActive);
        var pageResult = userRepository.findAll(spec,
                PageRequest.of(page, size, Sort.by("createdAt").descending()));
        return PageResponse.of(pageResult.map(u -> enrich(userMapper.toUserResponse(u))));
    }

    public UserResponse getById(Long id) {
        return enrich(userMapper.toUserResponse(findById(id)));
    }

    public UserResponse getByUsername(String username) {
        User user = userRepository.findByUsernameAndIsDeletedFalse(username)
                .orElseThrow(() -> AppException.notFound("User", username));
        return enrich(userMapper.toUserResponse(user));
    }

    /**
     * Resolves the department name and currently assigned license code so the
     * front-end can render them without a second round-trip per row.
     */
    private UserResponse enrich(UserResponse resp) {
        if (resp == null) return null;
        if (resp.getDepartmentId() != null) {
            Department d = departmentRepository.findById(resp.getDepartmentId()).orElse(null);
            if (d != null) resp.setDepartmentName(d.getName());
        }
        // Find the active assigned license for this user, if any.
        java.util.Optional<License> active = licenseRepository
                .findActiveLicenseForUser(resp.getId(), java.time.LocalDateTime.now());
        resp.setHasActiveLicense(active.isPresent());
        active.ifPresent(l -> resp.setLicenseCode(l.getCode()));
        if (resp.getHasActiveLicense() == null) resp.setHasActiveLicense(false);
        return resp;
    }

    // ─── Commands ────────────────────────────────────────────

    @Audited(action = AuditAction.CREATE, module = AuditModule.USER,
             entityType = "User", description = "User account created")
    @Transactional
    public UserResponse create(CreateUserRequest req) {
        // Phase 4 Stage 9B — enforce the admin-tunable min username length.
        // The setting is seeded with 4 in Stage 3D and is admin-editable
        // from the Security tab; reading it here (not a @Size on the DTO)
        // means the limit tracks the live setting without a redeploy.
        int minLen = securitySettings.getInt(
                com.qms.module.security.settings.service.SecuritySettingsService.K_MIN_USERNAME_LENGTH);
        String uname = req.getUsername() == null ? "" : req.getUsername().trim();
        if (uname.length() < minLen) {
            throw AppException.badRequest(
                    "Username must be at least " + minLen + " characters.");
        }

        // Uniqueness guards
        if (userRepository.existsByUsernameAndIsDeletedFalse(req.getUsername())) {
            throw AppException.conflict(
                    "Username '" + req.getUsername() + "' is already taken.");
        }
        // Email is optional — only check uniqueness when provided
        if (req.getEmail() != null && !req.getEmail().isBlank()
                && userRepository.existsByEmailAndIsDeletedFalse(req.getEmail())) {
            throw AppException.conflict(
                    "Email '" + req.getEmail() + "' is already registered.");
        }
        if (req.getEmployeeId() != null
                && userRepository.existsByEmployeeIdAndIsDeletedFalse(req.getEmployeeId())) {
            throw AppException.conflict(
                    "Employee ID '" + req.getEmployeeId() + "' is already in use.");
        }

        requireRealJoiningDate(req.getJoiningDate());

        // Validate password against active policy
        passwordPolicyService.enforcePolicy(req.getPassword());

        Set<Role> roles = resolveRoles(req.getRoleIds());
        VendorAccount.requireMayGive(roles, Set.of());

        String passwordHash = passwordEncoder.encode(req.getPassword());

        // Normalize optional fields — store null instead of blank for email/lastName
        String normalizedEmail    = (req.getEmail() != null && !req.getEmail().isBlank())
                                    ? req.getEmail().toLowerCase() : null;
        String normalizedLastName = (req.getLastName() != null && !req.getLastName().isBlank())
                                    ? req.getLastName() : null;

        User user = User.builder()
                .username(req.getUsername())
                .email(normalizedEmail)
                .passwordHash(passwordHash)
                .firstName(req.getFirstName())
                .lastName(normalizedLastName)
                .initials(req.getInitials() != null ? req.getInitials().toUpperCase() : null)
                .phone(req.getPhone())
                .joiningDate(req.getJoiningDate())
                .department(req.getDepartment())
                .departmentId(req.getDepartmentId())
                .isDeptReviewer(Boolean.TRUE.equals(req.getIsDeptReviewer()))
                .isQaReviewer(Boolean.TRUE.equals(req.getIsQaReviewer()))
                .designation(req.getDesignation())
                .designationId(designationBackfill.resolveId(req.getDesignation()).orElse(null))
                .employeeId(req.getEmployeeId())
                .isActive(true)
                .isEmailVerified(false)
                .failedLoginAttempts(0)
                .mustChangePassword(true)   // first-login: user must change password
                .roles(roles)
                .build();

        User saved = userRepository.save(user);
        // Track initial password in history so it can't be immediately reused
        passwordPolicyService.recordPasswordHistory(saved.getId(), passwordHash);
        log.info("User created: {} (id={})", saved.getUsername(), saved.getId());
        return enrich(userMapper.toUserResponse(saved));
    }

    /** Catches slips such as the year 1800; "not in the future" is checked on the request. */
    private static void requireRealJoiningDate(LocalDate day) {
        if (day != null && day.getYear() < 1950) {
            throw AppException.badRequest("Joining date looks wrong: the year cannot be before 1950.");
        }
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0)
    @Transactional
    public UserResponse update(Long id, UpdateUserRequest req) {
        User user = findById(id);
        VendorAccount.requireEditable(user);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(userMapper.toUserResponse(user)))
                .build());
        requireMayChange(user, req);

        if (req.getEmployeeId() != null
                && !req.getEmployeeId().equals(user.getEmployeeId())
                && userRepository.existsByEmployeeIdAndIsDeletedFalse(req.getEmployeeId())) {
            throw AppException.conflict(
                    "Employee ID '" + req.getEmployeeId() + "' is already in use.");
        }

        if (req.getFirstName()        != null) user.setFirstName(req.getFirstName());
        if (req.getLastName()         != null) user.setLastName(req.getLastName());
        if (req.getInitials()         != null) user.setInitials(req.getInitials().toUpperCase());
        if (req.getPhone()            != null) user.setPhone(req.getPhone());
        if (req.getJoiningDate()      != null) {
            requireRealJoiningDate(req.getJoiningDate());
            user.setJoiningDate(req.getJoiningDate());
        }
        if (req.getDepartment()       != null) user.setDepartment(req.getDepartment());
        if (req.getDepartmentId()     != null) user.setDepartmentId(req.getDepartmentId());
        if (req.getIsDeptReviewer()   != null) user.setIsDeptReviewer(req.getIsDeptReviewer());
        if (req.getIsQaReviewer()     != null) user.setIsQaReviewer(req.getIsQaReviewer());
        if (req.getDesignation()      != null) {
            user.setDesignation(req.getDesignation());
            // Phase 4 Stage 7K — keep the FK in lock-step. Unmatched strings
            // leave designation_id unchanged rather than nulling a prior FK;
            // the admin backfill report surfaces those for cleanup.
            designationBackfill.resolveId(req.getDesignation())
                    .ifPresent(user::setDesignationId);
        }
        if (req.getEmployeeId()       != null) user.setEmployeeId(req.getEmployeeId());
        if (req.getProfilePictureUrl() != null) user.setProfilePictureUrl(req.getProfilePictureUrl());
        if (req.getIsActive()         != null) {
            user.setIsActive(req.getIsActive());
            if (!req.getIsActive()) sessions.revokeAllForUser(id, "SWITCHED_OFF");
        }

        return enrich(userMapper.toUserResponse(userRepository.save(user)));
    }

    /** Without the right to edit users, a person may only change their own name, initials, phone and picture. */
    private void requireMayChange(User user, UpdateUserRequest req) {
        var me = orgSecurityService.currentUser().map(User::getId).orElse(null);
        if (Boolean.FALSE.equals(req.getIsActive())) requireNotMe(user.getId());
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        boolean editor = auth != null && auth.getAuthorities().stream().map(Object::toString)
                .anyMatch(a -> a.equals("USER_UPDATE") || a.equals("ROLE_SUPER_ADMIN"));
        if (editor || !user.getId().equals(me)) return;   // others are refused before they get here
        if (differs(req.getDepartment(), user.getDepartment()) || differs(req.getDepartmentId(), user.getDepartmentId())
                || differs(req.getIsDeptReviewer(), user.getIsDeptReviewer()) || differs(req.getIsQaReviewer(), user.getIsQaReviewer())
                || differs(req.getDesignation(), user.getDesignation()) || differs(req.getEmployeeId(), user.getEmployeeId())
                || differs(req.getJoiningDate(), user.getJoiningDate()) || differs(req.getIsActive(), user.getIsActive()))
            throw AppException.forbidden("You can change only your name, initials, phone and picture. Ask an administrator for the rest.");
    }

    private static boolean differs(Object wanted, Object now) {
        return wanted != null && !wanted.equals(now);
    }

    private void requireNotMe(Long id) {
        if (orgSecurityService.currentUser().map(User::getId).filter(id::equals).isPresent())
            throw AppException.badRequest("You cannot switch off your own account.");
    }

    /**
     * Replaces the user's entire role set.
     * Transactional — roles are swapped atomically.
     */
    @Audited(action = AuditAction.ROLE_ASSIGNED, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0)
    @Transactional
    public UserResponse assignRoles(Long userId, AssignRolesRequest req) {
        User user = findById(userId);
        VendorAccount.requireEditable(user);
        Set<Role> newRoles = resolveRoles(req.getRoleIds());
        VendorAccount.requireMayGive(newRoles, user.getRoles());

        user.clearRoles();
        newRoles.forEach(user::addRole);

        User saved = userRepository.save(user);
        log.info("Roles updated for user '{}': {}", saved.getUsername(),
                newRoles.stream().map(Role::getName).toList());
        return userMapper.toUserResponse(saved);
    }

    /** Takes one role away, as decided in an access review; the other roles stay. */
    @Audited(action = AuditAction.ROLE_REMOVED, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0)
    @Transactional
    public UserResponse removeRole(Long userId, Long roleId, String why) {
        User user = findById(userId);
        VendorAccount.requireEditable(user);
        Role role = user.getRoles().stream().filter(r -> r.getId().equals(roleId)).findFirst().orElse(null);
        if (role != null) {
            if ("ADMIN".equals(role.getName()) && Boolean.TRUE.equals(user.getIsActive())
                    && userRepository.countOthersWithRole("ADMIN", userId) == 0) {
                throw AppException.badRequest("This is the only administrator. Give somebody else the Admin role first.");
            }
            AuditContextHolder.set(AuditContext.builder()
                    .oldValue(auditSerializer.serialize(userMapper.toUserResponse(user)))
                    .description("Role " + role.getName() + " removed from " + user.getUsername() + ": " + why)
                    .build());
            user.removeRole(role);
            log.info("Role {} removed from user '{}': {}", role.getName(), user.getUsername(), why);
        }
        return userMapper.toUserResponse(userRepository.save(user));
    }

    @Audited(action = AuditAction.PASSWORD_CHANGED, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest req) {
        User user = findById(userId);

        if (!passwordEncoder.matches(req.getCurrentPassword(), user.getPasswordHash())) {
            throw AppException.badRequest("Current password is incorrect.");
        }
        if (!req.getNewPassword().equals(req.getConfirmPassword())) {
            throw AppException.badRequest("New password and confirm password do not match.");
        }

        if (passwordEncoder.matches(req.getNewPassword(), user.getPasswordHash())) {
            throw AppException.badRequest("The new password must be different from your current one.");
        }

        // Policy: complexity rules
        passwordPolicyService.enforcePolicy(req.getNewPassword());

        // Policy: cannot reuse recent passwords
        passwordPolicyService.enforcePasswordHistory(userId, req.getNewPassword());

        String newHash = passwordEncoder.encode(req.getNewPassword());

        // Set all fields on the entity and save in ONE call.
        // Do NOT use the @Modifying updatePassword() + save() pattern — that
        // causes the stale in-memory entity to overwrite the new hash in the DB.
        user.setPasswordHash(newHash);
        user.setPasswordChangedAt(LocalDateTime.now());
        user.setMustChangePassword(false);
        userRepository.save(user);

        // Record new hash in history + prune old entries
        passwordPolicyService.recordPasswordHistory(userId, newHash);

        sessions.revokeAllExcept(userId, UserSessionService.currentKey(), "PASSWORD_CHANGED");
        log.info("Password changed for user '{}'", user.getUsername());
    }

    @Audited(action = AuditAction.PASSWORD_RESET_COMPLETED, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false,
             description = "Admin reset user password")
    @Transactional
    public void adminResetPassword(Long userId, String newPassword) {
        User user = findById(userId);
        VendorAccount.requireEditable(user);

        // Enforce password complexity rules — admin-set temp passwords must
        // also satisfy the active password policy.
        passwordPolicyService.enforcePolicy(newPassword);

        String newHash = passwordEncoder.encode(newPassword);

        // Single save — avoids stale-entity overwrite of new hash
        user.setPasswordHash(newHash);
        user.setPasswordChangedAt(LocalDateTime.now());
        user.setMustChangePassword(true); // Force user to choose their own password on next login
        userRepository.save(user);

        passwordPolicyService.recordPasswordHistory(userId, newHash);
        sessions.revokeAllForUser(userId, "PASSWORD_RESET");
        log.info("Admin reset password for user '{}' — mustChangePassword set", user.getUsername());
    }

    @Transactional
    public void initiateForgotPassword(String email) {
        // The answer is the same either way, so nobody learns whether an address has an account.
        User user = userRepository.findByEmailAndIsDeletedFalse(email).orElse(null);
        if (user == null) {
            log.info("Password reset asked for an address without an account");
            return;
        }

        String token = UUID.randomUUID().toString();
        // Store the plain UUID — it is already 128-bit random, so BCrypt provides no benefit
        // and would prevent direct DB lookup via findByPasswordResetToken().
        user.setPasswordResetToken(token);
        user.setPasswordResetTokenExpiry(LocalDateTime.now().plusHours(2));
        userRepository.save(user);

        // TODO: wire up email service and remove this log statement before shipping
        // emailService.sendPasswordResetEmail(user.getEmail(), token);
        log.info("Password reset initiated for '{}' — token must be delivered via email only",
                user.getEmail());
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        if (!req.getNewPassword().equals(req.getConfirmPassword())) {
            throw AppException.badRequest("Passwords do not match.");
        }

        // Direct indexed lookup — token is stored as a plain UUID (not BCrypt-hashed)
        // so we can look it up efficiently rather than scanning all rows.
        User user = userRepository.findByPasswordResetTokenAndIsDeletedFalse(req.getToken())
                .filter(u -> u.getPasswordResetTokenExpiry() != null
                        && u.getPasswordResetTokenExpiry().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> AppException.badRequest(
                        "Password reset token is invalid or has expired."));

        // Enforce complexity and history rules
        passwordPolicyService.enforcePolicy(req.getNewPassword());
        passwordPolicyService.enforcePasswordHistory(user.getId(), req.getNewPassword());

        String newHash = passwordEncoder.encode(req.getNewPassword());

        // Single save — avoids stale-entity overwrite of new hash
        user.setPasswordHash(newHash);
        user.setPasswordChangedAt(LocalDateTime.now());
        user.setPasswordResetToken(null);
        user.setPasswordResetTokenExpiry(null);
        user.setMustChangePassword(false);
        userRepository.save(user);

        passwordPolicyService.recordPasswordHistory(user.getId(), newHash);

        sessions.revokeAllForUser(user.getId(), "PASSWORD_RESET");
        log.info("Password successfully reset for '{}'", user.getUsername());
    }

    /**
     * Phase 4 Stage 9A — admin clears a lockout imposed by the login-
     * failure guard. Captured as an ADMIN_UNLOCK e-signature so the
     * audit trail names who cleared the lock and why. No-op (still
     * requires the signature) if the user is not currently locked,
     * so operators can't bypass the Part-11 capture by pre-emptively
     * stamping a fresh account.
     */
    @Audited(action = AuditAction.UPDATE, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false,
             description = "User account unlocked by admin")
    @Transactional
    public void unlockUser(Long id, String signaturePassword, String reason) {
        User user = findById(id);
        if (reason == null || reason.isBlank()) {
            throw AppException.badRequest("A reason is required to unlock a user account.");
        }
        esignatureService.require(signaturePassword, "ADMIN_UNLOCK",
                "USER", user.getId(), user.getUsername(),
                "ACCOUNT_UNLOCK",
                Boolean.TRUE.equals(user.getIsActive()) ? "ACTIVE" : "INACTIVE",
                reason);
        user.setLockedUntil(null);
        user.setFailedLoginAttempts(0);
        userRepository.save(user);
        log.info("User id={} unlocked by admin (reason: {})", id, reason);
    }

    @Audited(action = AuditAction.ENABLE, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false,
             description = "User account enabled")
    @Transactional
    public void activateUser(Long id) {
        VendorAccount.requireMaySwitch(findById(id));
        userRepository.updateActiveStatus(id, true);
        log.info("User id={} activated", id);
    }

    @Audited(action = AuditAction.DISABLE, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false,
             description = "User account disabled")
    @Transactional
    public void deactivateUser(Long id) {
        VendorAccount.requireMaySwitch(findById(id));
        requireNotMe(id);
        userRepository.updateActiveStatus(id, false);
        sessions.revokeAllForUser(id, "SWITCHED_OFF");
        log.info("User id={} deactivated", id);
    }

    /**
     * P1 · Batch-10 — bulk user maintenance.
     * Iterates the id list and applies the action, catching per-user
     * errors so one bad id doesn't abort the whole run. The per-user
     * change is routed through the existing single-user helpers so the
     * audit trail and e-sign expectations stay consistent.
     */
    @Transactional
    public java.util.Map<String, Object> bulkUpdate(
            com.qms.module.user.dto.request.BulkUserUpdateRequest req) {
        String action = req.getAction() == null ? "" : req.getAction().trim();
        java.util.List<Long> ok = new java.util.ArrayList<>();
        java.util.Map<Long, String> fail = new java.util.LinkedHashMap<>();
        for (Long id : req.getUserIds()) {
            try {
                switch (action) {
                    case "deactivate" -> deactivateUser(id);
                    case "activate"   -> activateUser(id);
                    case "assignDepartment" -> {
                        if (req.getDepartment() == null || req.getDepartment().isBlank())
                            throw new IllegalArgumentException("department is required");
                        var u = findById(id);
                        VendorAccount.requireEditable(u);
                        u.setDepartment(req.getDepartment());
                        userRepository.save(u);
                    }
                    case "assignRole" -> {
                        if (req.getRoleName() == null || req.getRoleName().isBlank())
                            throw new IllegalArgumentException("roleName is required");
                        var u = findById(id);
                        var role = roleRepository.findByNameAndIsDeletedFalse(req.getRoleName())
                                .orElseThrow(() -> new IllegalArgumentException("Unknown role: " + req.getRoleName()));
                        VendorAccount.requireEditable(u);
                        VendorAccount.requireMayGive(Set.of(role), u.getRoles());
                        u.getRoles().add(role);
                        userRepository.save(u);
                    }
                    default -> throw new IllegalArgumentException("Unknown action: " + action);
                }
                ok.add(id);
            } catch (Exception e) {
                fail.put(id, e.getMessage());
            }
        }
        log.info("Bulk user update action='{}' ok={} fail={}", action, ok.size(), fail.size());
        return java.util.Map.of("action", action, "succeeded", ok, "failed", fail);
    }

    @Audited(action = AuditAction.DELETE, module = AuditModule.USER,
             entityType = "User", entityIdArgIndex = 0, captureNewValue = false,
             description = "User account deleted")
    @Transactional
    public void softDelete(Long id) {
        User user = findById(id);
        VendorAccount.requireEditable(user);
        AuditContextHolder.set(AuditContext.builder()
                .oldValue(auditSerializer.serialize(userMapper.toUserResponse(user)))
                .build());
        user.setIsDeleted(true);
        user.setIsActive(false);
        userRepository.save(user);
        log.info("User soft-deleted: {} (id={})", user.getUsername(), id);
    }

    // ─── /me — current authenticated user ────────────────────

    /**
     * Returns the profile and full permission payload for the currently
     * authenticated user.  Permissions are delivered in three shapes:
     *   • permissionSet          – flat Set for O(1) contains() checks
     *   • permissionsByModule    – grouped map for page-level gating
     *   • moduleAccess           – boolean per module for nav-item visibility
     */
    public MeResponse getMe() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepository.findByUsernameAndIsDeletedFalse(username)
                .orElseThrow(() -> AppException.notFound("User", username));

        // The same set the server checks: roles, positions and personal settings together.
        List<Permission> allPerms = permissionRepository
                .findAllByNameInAndIsDeletedFalse(effectivePermissions.of(user));

        // Flat name set — for quick front-end checks
        Set<String> permissionSet = allPerms.stream()
                .map(Permission::getName)
                .collect(Collectors.toSet());

        // Grouped by module — for show/hide at page level. Mutable so we can
        // splice in positional grants below (QA Head etc.).
        Map<String, List<String>> permissionsByModule = allPerms.stream()
                .collect(Collectors.groupingBy(
                        Permission::getModule,
                        Collectors.mapping(Permission::getName, Collectors.toList())
                ));

        // ── Positional permission grants ─────────────────────────
        // QA Head (HOD of any QA-typed department) gets full access to the
        // Audit and Reports modules — even though no role-based grant
        // carries them. Mirrors the @PreAuthorize gates on AuditLogController,
        // DashboardController and ReportManagerController so the UI nav and
        // per-permission gates align with the backend.
        if (orgSecurityService.isUserQaHead(user)) {
            // Audit
            permissionSet.add("AUDIT_VIEW");
            permissionSet.add("AUDIT_EXPORT");
            permissionsByModule.computeIfAbsent("AUDIT", k -> new java.util.ArrayList<>())
                    .addAll(List.of("AUDIT_VIEW", "AUDIT_EXPORT"));
            // Reports
            permissionSet.add("REPORT_VIEW");
            permissionSet.add("REPORT_EXPORT");
            permissionsByModule.computeIfAbsent("REPORT", k -> new java.util.ArrayList<>())
                    .addAll(List.of("REPORT_VIEW", "REPORT_EXPORT"));
        }

        // Boolean per module — for nav-item visibility
        Map<String, Boolean> moduleAccess = new LinkedHashMap<>();
        for (String mod : List.of("USER", "QMS", "DMS", "LMS", "REPORT", "AUDIT")) {
            // QMS has one permission module per record type (QMS_CAPA, QMS_DEVIATION …).
            moduleAccess.put(mod, permissionsByModule.keySet().stream()
                    .anyMatch(m -> m.equals(mod) || m.startsWith(mod + "_")));
        }
        // The old "QMS" permissions open no record any more; only those of a record type do.
        moduleAccess.put("QMS", Boolean.TRUE.equals(user.getIsSystem())
                || permissionsByModule.keySet().stream().anyMatch(m -> m.startsWith("QMS_")));

        Set<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toSet());

        // mustChangePassword: true if flag is set OR password has expired per policy
        boolean mustChange = Boolean.TRUE.equals(user.getMustChangePassword())
                || isPasswordExpiredForUser(user);

        var tester = com.qms.security.esign.SigningPassword.tester().orElse(null);

        // Resolve a display-friendly dept name once so the UI can render it
        // without a second round-trip.
        String departmentName = null;
        if (user.getDepartmentId() != null) {
            departmentName = departmentRepository.findById(user.getDepartmentId())
                    .map(Department::getName)
                    .orElse(null);
        }

        return MeResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .firstName(user.getFirstName())
                .lastName(user.getLastName())
                .phone(user.getPhone())
                .department(user.getDepartment())
                .departmentId(user.getDepartmentId())
                .departmentName(departmentName)
                .designation(user.getDesignation())
                .employeeId(user.getEmployeeId())
                .profilePictureUrl(user.getProfilePictureUrl())
                .isActive(user.getIsActive())
                .lastLoginAt(user.getLastLoginAt())
                .mustChangePassword(mustChange && tester == null)
                .mayTestAs(testAs.mayUse())
                .testedBy(tester == null ? null : tester.username())
                .roles(roles)
                .permissionSet(permissionSet)
                .permissionsByModule(permissionsByModule)
                .moduleAccess(moduleAccess)
                .qaHead(orgSecurityService.isUserQaHead(user))
                .products(products.active())
                .sessionIdleMinutes(securitySettings.getInt(
                        com.qms.module.security.settings.service.SecuritySettingsService.K_SESSION_IDLE_MINUTES))
                .build();
    }

    // ─── Internal helpers ────────────────────────────────────

    private boolean isPasswordExpiredForUser(User user) {
        int validPeriod = passwordPolicyService.getActiveValidPeriod();
        if (validPeriod <= 0) return false;
        if (user.getPasswordChangedAt() == null) return true;
        return user.getPasswordChangedAt().plusDays(validPeriod).isBefore(LocalDateTime.now());
    }

    User findById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> AppException.notFound("User", id));
    }

    private Set<Role> resolveRoles(Set<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            // Default to EMPLOYEE role
            return roleRepository.findByNameAndIsDeletedFalse("EMPLOYEE")
                    .map(r -> (Set<Role>) new java.util.HashSet<>(Set.of(r)))
                    .orElse(Collections.emptySet());
        }

        Set<Role> roles = roleRepository.findAllByIdInAndIsDeletedFalse(roleIds);
        if (roles.size() != roleIds.size()) {
            throw AppException.badRequest(
                    "One or more role IDs are invalid or do not exist.");
        }
        return roles;
    }
}
