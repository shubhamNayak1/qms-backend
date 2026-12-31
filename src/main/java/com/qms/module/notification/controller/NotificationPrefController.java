package com.qms.module.notification.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.notification.entity.NotificationPref;
import com.qms.module.notification.service.NotificationPrefService;
import com.qms.module.org.service.OrgSecurityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Block #18 — in-app notification preferences.
 *
 * Users manage their own prefs under /me/prefs; HODs (or SUPER_ADMIN) set
 * department defaults under /depts/{deptId}/prefs.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notification preferences")
@SecurityRequirement(name = "bearerAuth")
public class NotificationPrefController {

    private final NotificationPrefService prefService;
    private final OrgSecurityService      orgSecurity;

    @GetMapping("/me/prefs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<NotificationPref>>> myPrefs() {
        var u = orgSecurity.currentUser().orElseThrow();
        return ApiResponse.ok(prefService.listForUser(u.getId()));
    }

    @PutMapping("/me/prefs/{eventCode}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Set a mute / snooze on one event code for the current user")
    public ResponseEntity<ApiResponse<NotificationPref>> setMine(
            @PathVariable String eventCode,
            @RequestBody Map<String, Object> body) {
        var u = orgSecurity.currentUser().orElseThrow();
        boolean muted = Boolean.TRUE.equals(body.get("muted"));
        LocalDateTime snooze = body.get("snoozedUntil") == null ? null
                : LocalDateTime.parse(body.get("snoozedUntil").toString());
        return ApiResponse.ok(prefService.setUserPref(u.getId(), eventCode, muted, snooze));
    }

    @GetMapping("/depts/{deptId}/prefs")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or @orgSecurity.isCurrentUserHodOf(#deptId)")
    public ResponseEntity<ApiResponse<List<NotificationPref>>> deptPrefs(@PathVariable Long deptId) {
        return ApiResponse.ok(prefService.listForDept(deptId));
    }

    @PutMapping("/depts/{deptId}/prefs/{eventCode}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN') or @orgSecurity.isCurrentUserHodOf(#deptId)")
    @Operation(summary = "Set a dept-wide default for one event code — HOD only")
    public ResponseEntity<ApiResponse<NotificationPref>> setDept(
            @PathVariable Long deptId, @PathVariable String eventCode,
            @RequestBody Map<String, Object> body) {
        boolean muted = Boolean.TRUE.equals(body.get("muted"));
        LocalDateTime snooze = body.get("snoozedUntil") == null ? null
                : LocalDateTime.parse(body.get("snoozedUntil").toString());
        return ApiResponse.ok(prefService.setDeptPref(deptId, eventCode, muted, snooze));
    }
}
