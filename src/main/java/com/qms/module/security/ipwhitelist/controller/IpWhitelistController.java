package com.qms.module.security.ipwhitelist.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.security.ipwhitelist.entity.IpWhitelistRule;
import com.qms.module.security.ipwhitelist.service.IpWhitelistService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/ip-whitelist")
@RequiredArgsConstructor
@Tag(name = "Admin · IP whitelist")
@SecurityRequirement(name = "bearerAuth")
public class IpWhitelistController {

    private final IpWhitelistService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<List<IpWhitelistRule>>> list() {
        return ApiResponse.ok(service.listAll());
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<IpWhitelistRule>> save(@RequestBody IpWhitelistRule req) {
        return ApiResponse.ok(service.save(req));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.noContent("Rule removed");
    }
}
