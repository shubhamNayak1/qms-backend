package com.qms.module.user.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.user.dto.request.UserGroupMemberRequest;
import com.qms.module.user.dto.request.UserGroupRequest;
import com.qms.module.user.dto.response.UserGroupResponse;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserGroup;
import com.qms.module.user.entity.UserGroupMember;
import com.qms.module.user.repository.UserGroupMemberRepository;
import com.qms.module.user.repository.UserGroupRepository;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Phase 4 Stage 8I — CFT / user-group CRUD + membership management.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserGroupService {

    private final UserGroupRepository       groupRepository;
    private final UserGroupMemberRepository memberRepository;
    private final UserRepository            userRepository;

    public List<UserGroupResponse> list(boolean activeOnly) {
        List<UserGroup> rows = activeOnly
                ? groupRepository.findByIsActiveTrueAndIsDeletedFalseOrderByNameAsc()
                : groupRepository.findByIsDeletedFalseOrderByNameAsc();
        return rows.stream().map(this::toResponseSummary).toList();
    }

    public UserGroupResponse getById(Long id) {
        UserGroup g = findOrThrow(id);
        return toResponseWithMembers(g);
    }

    public List<UserGroupResponse> listForUser(Long userId) {
        return groupRepository.findActiveGroupsForUser(userId).stream()
                .map(this::toResponseSummary).toList();
    }

    @Audited(action = AuditAction.CREATE, module = AuditModule.USER,
             entityType = "UserGroup", description = "User group created")
    @Transactional
    public UserGroupResponse create(UserGroupRequest req) {
        if (groupRepository.existsByCodeAndIsDeletedFalse(req.getCode())) {
            throw AppException.conflict("Group code already exists: " + req.getCode());
        }
        UserGroup g = UserGroup.builder()
                .code(req.getCode())
                .name(req.getName())
                .description(req.getDescription())
                .purpose(req.getPurpose())
                .isActive(req.getIsActive() == null ? Boolean.TRUE : req.getIsActive())
                .createdBy(currentUsername())
                .build();
        g = groupRepository.save(g);
        log.info("User group created id={} code={}", g.getId(), g.getCode());
        return toResponseWithMembers(g);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.USER,
             entityType = "UserGroup", entityIdArgIndex = 0, description = "User group updated")
    @Transactional
    public UserGroupResponse update(Long id, UserGroupRequest req) {
        UserGroup g = findOrThrow(id);
        if (req.getCode() != null && !req.getCode().equals(g.getCode())) {
            if (groupRepository.existsByCodeAndIsDeletedFalse(req.getCode())) {
                throw AppException.conflict("Group code already exists: " + req.getCode());
            }
            g.setCode(req.getCode());
        }
        if (req.getName()        != null) g.setName(req.getName());
        if (req.getDescription() != null) g.setDescription(req.getDescription());
        if (req.getPurpose()     != null) g.setPurpose(req.getPurpose());
        if (req.getIsActive()    != null) g.setIsActive(req.getIsActive());
        return toResponseWithMembers(groupRepository.save(g));
    }

    @Audited(action = AuditAction.DELETE, module = AuditModule.USER,
             entityType = "UserGroup", entityIdArgIndex = 0, description = "User group retired (soft)")
    @Transactional
    public void retire(Long id) {
        UserGroup g = findOrThrow(id);
        g.setIsDeleted(true);
        g.setIsActive(false);
        groupRepository.save(g);
    }

    // ── Membership ────────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.USER,
             entityType = "UserGroup", entityIdArgIndex = 0, description = "Member added to user group")
    @Transactional
    public UserGroupResponse addMember(Long groupId, UserGroupMemberRequest req) {
        UserGroup g = findOrThrow(groupId);
        User u = userRepository.findByIdAndIsDeletedFalse(req.getUserId())
                .orElseThrow(() -> AppException.notFound("User", req.getUserId()));

        String role = (req.getRoleInGroup() == null || req.getRoleInGroup().isBlank())
                ? "MEMBER" : req.getRoleInGroup();

        memberRepository.findByGroup_IdAndUserId(groupId, u.getId()).ifPresent(existing -> {
            // Idempotent update of the role on a re-add.
            existing.setRoleInGroup(role);
            memberRepository.save(existing);
        });

        if (memberRepository.findByGroup_IdAndUserId(groupId, u.getId()).isEmpty()) {
            UserGroupMember m = UserGroupMember.builder()
                    .group(g)
                    .userId(u.getId())
                    .roleInGroup(role)
                    .addedBy(currentUsername())
                    .build();
            memberRepository.save(m);
        }
        return toResponseWithMembers(groupRepository.findByIdAndIsDeletedFalse(groupId).orElseThrow());
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.USER,
             entityType = "UserGroup", entityIdArgIndex = 0, description = "Member removed from user group")
    @Transactional
    public UserGroupResponse removeMember(Long groupId, Long userId) {
        findOrThrow(groupId);
        memberRepository.deleteByGroup_IdAndUserId(groupId, userId);
        return toResponseWithMembers(groupRepository.findByIdAndIsDeletedFalse(groupId).orElseThrow());
    }

    // ── Helpers ───────────────────────────────────────────────

    private UserGroup findOrThrow(Long id) {
        return groupRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("UserGroup", id));
    }

    private UserGroupResponse toResponseSummary(UserGroup g) {
        return UserGroupResponse.builder()
                .id(g.getId())
                .code(g.getCode())
                .name(g.getName())
                .description(g.getDescription())
                .purpose(g.getPurpose())
                .isActive(g.getIsActive())
                .createdAt(g.getCreatedAt())
                .updatedAt(g.getUpdatedAt())
                .createdBy(g.getCreatedBy())
                .memberCount(g.getMembers() == null ? 0 : g.getMembers().size())
                .build();
    }

    private UserGroupResponse toResponseWithMembers(UserGroup g) {
        List<UserGroupMember> members = memberRepository
                .findByGroup_IdOrderByRoleInGroupDescAddedAtAsc(g.getId());
        List<UserGroupResponse.MemberSummary> memberSummaries = members.stream()
                .map(m -> {
                    User u = userRepository.findById(m.getUserId()).orElse(null);
                    return UserGroupResponse.MemberSummary.builder()
                            .id(m.getId())
                            .userId(m.getUserId())
                            .username(u != null ? u.getUsername() : null)
                            .fullName(u != null ? u.getFullName()  : null)
                            .roleInGroup(m.getRoleInGroup())
                            .addedAt(m.getAddedAt())
                            .addedBy(m.getAddedBy())
                            .build();
                }).toList();

        UserGroupResponse resp = toResponseSummary(g);
        resp.setMemberCount(memberSummaries.size());
        resp.setMembers(memberSummaries);
        return resp;
    }

    private String currentUsername() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getName() != null ? a.getName() : "SYSTEM";
    }
}
