package com.qms.module.qms.changecontrol.cft.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.org.repository.DepartmentRepository;
import com.qms.module.qms.changecontrol.cft.entity.CftGroup;
import com.qms.module.qms.changecontrol.cft.repository.CftGroupRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserGroup;
import com.qms.module.user.entity.UserGroupMember;
import com.qms.module.user.repository.UserGroupMemberRepository;
import com.qms.module.user.repository.UserGroupRepository;
import com.qms.module.user.repository.UserRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** The teams QA can invite for department comments. Admin changes them under "User groups" (purpose CFT). */
@RestController
@RequestMapping("/api/v1/qms/cc/cft")
@RequiredArgsConstructor
@Tag(name = "CC CFT Groups", description = "Cross-Functional Team rosters for Change Control reviewer-side selection")
@SecurityRequirement(name = "bearerAuth")
public class CftGroupController {

    private final CftGroupRepository        repo;
    private final UserGroupRepository       userGroups;
    private final UserGroupMemberRepository userGroupMembers;
    private final UserRepository            users;
    private final DepartmentRepository      departments;

    @GetMapping("/groups")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List the teams that can be invited, each with its departments",
               description = "The built-in teams and the Admin user groups with the purpose CFT; a group stands for the departments of its members. "
                           + "Teams without a department are left out.")
    public ResponseEntity<ApiResponse<List<Team>>> groups() {
        Set<Long> active = departments.findAllByIsDeletedFalseOrderByNameAsc().stream()
                .filter(d -> Boolean.TRUE.equals(d.getIsActive())).map(d -> d.getId())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<Team> teams = new ArrayList<>();
        for (CftGroup g : repo.findAllByActiveTrueOrderBySortOrderAscNameAsc()) {
            add(teams, g.getCode(), g.getName(), g.getDescription(),
                    WHOLE_SITE.equals(g.getCode()) ? active : idsIn(g.getMemberDepartmentIds()), active);
        }
        for (UserGroup g : userGroups.findByIsActiveTrueAndIsDeletedFalseOrderByNameAsc()) {
            if (!"CFT".equalsIgnoreCase(g.getPurpose())) continue;
            List<Long> people = userGroupMembers.findByGroup_IdAndRemovedAtIsNullOrderByRoleInGroupDescAddedAtAsc(g.getId())
                    .stream().map(UserGroupMember::getUserId).toList();
            Set<Long> theirs = users.findAllById(people).stream()
                    .filter(u -> Boolean.TRUE.equals(u.getIsActive()) && u.getDepartmentId() != null)
                    .map(User::getDepartmentId).collect(Collectors.toCollection(LinkedHashSet::new));
            add(teams, g.getCode(), g.getName(), g.getDescription(), theirs, active);
        }
        return ApiResponse.ok(teams);
    }

    private static final String WHOLE_SITE = "FULL_SITE_CFT";

    public record Team(String code, String name, String description, String memberDepartmentIds) {}

    private static void add(List<Team> teams, String code, String name, String description, Set<Long> ids, Set<Long> active) {
        String members = ids.stream().filter(active::contains).map(String::valueOf).collect(Collectors.joining(","));
        if (!members.isEmpty()) teams.add(new Team(code, name, description, members));
    }

    private static Set<Long> idsIn(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return Arrays.stream(csv.split(",")).map(String::trim).filter(x -> x.matches("\\d+")).map(Long::valueOf)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
