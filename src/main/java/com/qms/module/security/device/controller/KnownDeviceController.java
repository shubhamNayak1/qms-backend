package com.qms.module.security.device.controller;

import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.device.entity.KnownDevice;
import com.qms.module.security.device.service.DeviceRecognitionService;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/security/devices")
@RequiredArgsConstructor
@Tag(name = "Security · Known devices")
@SecurityRequirement(name = "bearerAuth")
public class KnownDeviceController {

    private final DeviceRecognitionService devices;
    private final OrgSecurityService       security;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List devices the calling user has signed in from. Shows subnet, not full IP.")
    public ResponseEntity<ApiResponse<List<KnownDevice>>> mine() {
        User u = me();
        return ApiResponse.ok(devices.listFor(u.getId()));
    }

    @PostMapping("/{id}/trust")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> trust(@PathVariable Long id) {
        User u = me();
        devices.setTrusted(u.getId(), id, true);
        return ApiResponse.noContent("Device marked as trusted");
    }

    @PostMapping("/{id}/forget")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> forget(@PathVariable Long id) {
        User u = me();
        devices.forget(u.getId(), id);
        return ApiResponse.noContent("Device forgotten");
    }

    private User me() {
        return security.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required."));
    }
}
