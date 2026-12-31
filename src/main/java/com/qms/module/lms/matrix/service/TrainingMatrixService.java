package com.qms.module.lms.matrix.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.lms.matrix.entity.RoleRequirement;
import com.qms.module.lms.matrix.entity.UserRequirement;
import com.qms.module.lms.matrix.repository.RoleRequirementRepository;
import com.qms.module.lms.matrix.repository.UserRequirementRepository;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Phase 3 Block #8 — Role × SOP training matrix.
 *
 * Key operations:
 *   saveRoleRequirement()    create/update one cell of the matrix
 *   deleteRoleRequirement()
 *   rebuildForUser(userId)   expand roles → per-user UserRequirement rows
 *   rebuildForProgram(pid)   e.g. after an SOP revision — fan out
 *                            UserRequirement rows across every holder
 *                            of a role that requires this program,
 *                            marked source = SOP_REVISION with due_by
 *                            computed from due_within_days.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrainingMatrixService {

    private final RoleRequirementRepository roleReqRepo;
    private final UserRequirementRepository userReqRepo;
    private final UserRepository            userRepo;

    // ── Role × Program CRUD ──

    @Transactional(readOnly = true)
    public List<RoleRequirement> listRoleRequirements() {
        return roleReqRepo.findAllByIsDeletedFalse();
    }

    @Transactional
    public RoleRequirement saveRoleRequirement(RoleRequirement req) {
        if (req.getRoleId() == null || req.getProgramId() == null) {
            throw AppException.badRequest("roleId and programId are required.");
        }
        RoleRequirement row = roleReqRepo
                .findByRoleIdAndProgramIdAndIsDeletedFalse(req.getRoleId(), req.getProgramId())
                .orElseGet(RoleRequirement::new);
        row.setRoleId(req.getRoleId());
        row.setProgramId(req.getProgramId());
        row.setMandatory(req.isMandatory());
        row.setDueWithinDays(req.getDueWithinDays());
        row.setNotes(req.getNotes());
        return roleReqRepo.save(row);
    }

    @Transactional
    public void deleteRoleRequirement(Long id) {
        RoleRequirement r = roleReqRepo.findById(id)
                .orElseThrow(() -> AppException.notFound("RoleRequirement", id));
        r.setIsDeleted(true);
        roleReqRepo.save(r);
    }

    // ── User expansion ──

    @Transactional(readOnly = true)
    public List<UserRequirement> listUserRequirements(Long userId) {
        return userReqRepo.findAllByUserIdAndIsDeletedFalse(userId);
    }

    @Transactional
    public int rebuildForUser(Long userId) {
        User u = userRepo.findById(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));
        LocalDate today = LocalDate.now(ZoneIds.app());
        int created = 0;
        for (Role role : u.getRoles()) {
            for (RoleRequirement rr : roleReqRepo.findAllByRoleIdAndIsDeletedFalse(role.getId())) {
                if (!rr.isMandatory()) continue;
                var existing = userReqRepo.findByUserIdAndProgramIdAndIsDeletedFalse(userId, rr.getProgramId());
                if (existing.isPresent()) continue;
                userReqRepo.save(UserRequirement.builder()
                        .userId(userId)
                        .programId(rr.getProgramId())
                        .source(UserRequirement.Source.ROLE)
                        .sourceRoleId(role.getId())
                        .dueBy(rr.getDueWithinDays() == null ? null : today.plusDays(rr.getDueWithinDays()))
                        .status(UserRequirement.Status.PENDING)
                        .build());
                created++;
            }
        }
        log.info("Rebuilt matrix for user {}: {} new UserRequirement rows", userId, created);
        return created;
    }

    /**
     * Fan out after an SOP revision — every current holder of a role that
     * requires this program gets a fresh SOP_REVISION row even if their
     * previous row was COMPLETED. The old COMPLETED row stays as history.
     */
    @Transactional
    public int rebuildForProgram(Long programId) {
        LocalDate today = LocalDate.now(ZoneIds.app());
        List<RoleRequirement> roleReqs = roleReqRepo.findAllByProgramIdAndIsDeletedFalse(programId);
        int created = 0;
        for (RoleRequirement rr : roleReqs) {
            List<User> holders = userRepo.findAll().stream()
                    .filter(u -> !Boolean.TRUE.equals(u.getIsSystem())
                            && u.getRoles().stream().anyMatch(r -> r.getId().equals(rr.getRoleId())))
                    .toList();
            for (User u : holders) {
                var existing = userReqRepo.findByUserIdAndProgramIdAndIsDeletedFalse(u.getId(), programId);
                if (existing.isPresent() && existing.get().getStatus() != UserRequirement.Status.COMPLETED) {
                    // still outstanding → leave it, don't duplicate
                    continue;
                }
                if (existing.isPresent()) {
                    // soft-archive the old COMPLETED record so a fresh one can hold the unique
                    existing.get().setIsDeleted(true);
                    userReqRepo.save(existing.get());
                }
                userReqRepo.save(UserRequirement.builder()
                        .userId(u.getId())
                        .programId(programId)
                        .source(UserRequirement.Source.SOP_REVISION)
                        .sourceRoleId(rr.getRoleId())
                        .dueBy(rr.getDueWithinDays() == null ? null : today.plusDays(rr.getDueWithinDays()))
                        .status(UserRequirement.Status.PENDING)
                        .build());
                created++;
            }
        }
        log.info("SOP revision fan-out for program {}: {} new UserRequirement rows", programId, created);
        return created;
    }

    @Transactional
    public UserRequirement markCompleted(Long userRequirementId) {
        UserRequirement r = userReqRepo.findById(userRequirementId)
                .orElseThrow(() -> AppException.notFound("UserRequirement", userRequirementId));
        r.setStatus(UserRequirement.Status.COMPLETED);
        r.setCompletedAt(ZoneIds.nowApp());
        return userReqRepo.save(r);
    }
}
