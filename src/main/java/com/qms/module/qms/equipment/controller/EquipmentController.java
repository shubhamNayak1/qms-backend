package com.qms.module.qms.equipment.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.equipment.entity.Equipment;
import com.qms.module.qms.equipment.entity.EquipmentEvent;
import com.qms.module.qms.equipment.service.EquipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms/equipment")
@RequiredArgsConstructor
@Tag(name = "QMS · Equipment qualification")
@SecurityRequirement(name = "bearerAuth")
public class EquipmentController {

    private final EquipmentService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Equipment>>> list() { return ApiResponse.ok(service.list()); }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Equipment>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Create / update equipment")
    public ResponseEntity<ApiResponse<Equipment>> save(@RequestBody Equipment req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Equipment removed");
    }

    @GetMapping("/{id}/events")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<EquipmentEvent>>> events(@PathVariable Long id) {
        return ApiResponse.ok(service.events(id));
    }

    @PostMapping("/{id}/events")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Record IQ / OQ / PQ / CALIBRATION / PM / REPAIR / DECOMMISSION event. Auto-updates master.")
    public ResponseEntity<ApiResponse<EquipmentEvent>> recordEvent(
            @PathVariable("id") Long equipmentId, @RequestBody EquipmentEvent req) {
        return ApiResponse.ok(service.recordEvent(equipmentId, req));
    }
}
