package com.qms.module.qms.supplier.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.supplier.entity.Supplier;
import com.qms.module.qms.supplier.entity.SupplierQualification;
import com.qms.module.qms.supplier.service.SupplierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms/suppliers")
@RequiredArgsConstructor
@Tag(name = "QMS · Supplier qualification")
@SecurityRequirement(name = "bearerAuth")
public class SupplierController {

    private final SupplierService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<Supplier>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Supplier>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER','DEPT_HEAD')")
    @Operation(summary = "Create / update supplier (id in body for updates)")
    public ResponseEntity<ApiResponse<Supplier>> save(@RequestBody Supplier req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Supplier removed");
    }

    @GetMapping("/{id}/qualifications")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<SupplierQualification>>> qualifications(@PathVariable Long id) {
        return ApiResponse.ok(service.qualifications(id));
    }

    @PostMapping("/{id}/qualifications")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Record a qualification outcome — auto-updates supplier status + next_requal_date")
    public ResponseEntity<ApiResponse<SupplierQualification>> record(
            @PathVariable("id") Long supplierId, @RequestBody SupplierQualification req) {
        return ApiResponse.ok(service.recordQualification(supplierId, req));
    }
}
