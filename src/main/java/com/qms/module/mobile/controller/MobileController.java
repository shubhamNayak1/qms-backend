package com.qms.module.mobile.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.mobile.dto.MobileInboxItem;
import com.qms.module.mobile.entity.MobileDevice;
import com.qms.module.mobile.service.MobileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/mobile")
@RequiredArgsConstructor
@Tag(name = "Mobile · Companion API")
@SecurityRequirement(name = "bearerAuth")
public class MobileController {

    private final MobileService service;

    @PostMapping("/devices")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Register or refresh this install's push token")
    public ResponseEntity<ApiResponse<MobileDevice>> register(@RequestBody RegisterRequest req) {
        if (req.deviceId() == null || req.deviceId().isBlank())
            throw com.qms.common.exception.AppException.badRequest("The device id is missing.");
        return ApiResponse.ok(service.register(req.deviceId(), req.platform(), req.pushToken(),
                req.appVersion(), req.osVersion(), req.locale()));
    }

    @PostMapping("/devices/{deviceId}/drop")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> drop(@PathVariable String deviceId) {
        service.drop(deviceId);
        return ApiResponse.noContent("Device dropped");
    }

    @GetMapping("/devices")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<MobileDevice>>> list() {
        return ApiResponse.ok(service.myDevices());
    }

    @GetMapping("/inbox")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Flat, mobile-friendly list of QMS records awaiting my action across every module")
    public ResponseEntity<ApiResponse<List<MobileInboxItem>>> inbox() {
        return ApiResponse.ok(service.inbox());
    }

    public record RegisterRequest(String deviceId, MobileDevice.Platform platform, String pushToken,
                                  String appVersion, String osVersion, String locale) {}
}
