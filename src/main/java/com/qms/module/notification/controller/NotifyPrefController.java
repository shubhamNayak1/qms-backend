package com.qms.module.notification.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.notification.entity.EmailDeliveryLog;
import com.qms.module.notification.entity.UserDigestPref;
import com.qms.module.notification.entity.UserDigestPref.Frequency;
import com.qms.module.notification.entity.UserNotifyPref;
import com.qms.module.notification.repository.EmailDeliveryLogRepository;
import com.qms.module.notification.repository.UserNotifyPrefRepository;
import com.qms.module.notification.service.EmailDigestService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notify")
@RequiredArgsConstructor
@Tag(name = "Notifications · Preferences + Delivery Log")
@SecurityRequirement(name = "bearerAuth")
public class NotifyPrefController {

    private final UserNotifyPrefRepository   prefs;
    private final EmailDeliveryLogRepository deliveryLog;
    private final OrgSecurityService         orgSecurity;
    private final EmailDigestService         digest;

    @GetMapping("/prefs/mine")
    public ResponseEntity<ApiResponse<List<UserNotifyPref>>> myPrefs() {
        Long me = orgSecurity.currentUser().map(User::getId).orElseThrow();
        return ApiResponse.ok(prefs.findAllByUserIdAndIsDeletedFalseOrderByEventCodeAsc(me));
    }

    @PostMapping("/prefs/mine")
    public ResponseEntity<ApiResponse<UserNotifyPref>> setMyPref(@RequestBody Map<String, Object> body) {
        Long me = orgSecurity.currentUser().map(User::getId).orElseThrow();
        String eventCode = String.valueOf(body.get("eventCode"));
        boolean enabled  = Boolean.parseBoolean(String.valueOf(body.getOrDefault("enabled", true)));
        UserNotifyPref row = prefs.findByUserIdAndEventCodeAndIsDeletedFalse(me, eventCode)
                .orElseGet(UserNotifyPref::new);
        row.setUserId(me);
        row.setEventCode(eventCode);
        row.setEnabled(enabled);
        return ApiResponse.ok("Saved", prefs.save(row));
    }

    @GetMapping("/delivery-log")
    @PreAuthorize("hasRole('SUPER_ADMIN') or hasRole('QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<EmailDeliveryLog>>> recent() {
        return ApiResponse.ok(deliveryLog.findTop200ByOrderByDispatchedAtDesc());
    }

    @GetMapping("/delivery-log/mine")
    public ResponseEntity<ApiResponse<List<EmailDeliveryLog>>> mine() {
        Long me = orgSecurity.currentUser().map(User::getId).orElseThrow();
        return ApiResponse.ok(deliveryLog.findAllByRecipientUserIdOrderByDispatchedAtDesc(me));
    }

    // Phase 4 Stage 8M — digest cadence (IMMEDIATE / DAILY / WEEKLY).

    @GetMapping("/digest/mine")
    public ResponseEntity<ApiResponse<Map<String, String>>> myDigest() {
        Long me = orgSecurity.currentUser().map(User::getId).orElseThrow();
        Frequency f = digest.frequencyFor(me);
        return ApiResponse.ok(Map.of("frequency", f.name()));
    }

    @PostMapping("/digest/mine")
    public ResponseEntity<ApiResponse<UserDigestPref>> setMyDigest(@RequestBody Map<String, Object> body) {
        Long me = orgSecurity.currentUser().map(User::getId).orElseThrow();
        Frequency f;
        try { f = Frequency.valueOf(String.valueOf(body.getOrDefault("frequency", "IMMEDIATE")).toUpperCase()); }
        catch (Exception e) { f = Frequency.IMMEDIATE; }
        return ApiResponse.ok("Saved", digest.setFrequency(me, f));
    }
}
