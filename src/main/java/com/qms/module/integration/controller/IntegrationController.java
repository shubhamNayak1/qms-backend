package com.qms.module.integration.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.integration.entity.IntegrationConnector;
import com.qms.module.integration.entity.IntegrationMessage;
import com.qms.module.integration.service.IntegrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/integration")
@RequiredArgsConstructor
@Tag(name = "Integration · Hub")
@SecurityRequirement(name = "bearerAuth")
public class IntegrationController {

    private final IntegrationService service;

    @GetMapping("/connectors")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<IntegrationConnector>>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/connectors/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<IntegrationConnector>> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping("/connectors")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<IntegrationConnector>> save(@RequestBody IntegrationConnector req) {
        return ApiResponse.ok(service.save(req));
    }

    @GetMapping("/connectors/{id}/messages")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public ResponseEntity<ApiResponse<List<IntegrationMessage>>> messages(@PathVariable Long id) {
        return ApiResponse.ok(service.messages(id));
    }

    @PostMapping("/connectors/{id}/send")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Enqueue an outbound message")
    public ResponseEntity<ApiResponse<IntegrationMessage>> send(@PathVariable("id") Long connectorId,
                                                                 @RequestBody SendRequest req) {
        return ApiResponse.ok(service.enqueueOutbound(connectorId, req.topic(), req.payloadJson(), req.externalRef()));
    }

    @PostMapping("/connectors/{id}/ingest")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','QA_MANAGER')")
    @Operation(summary = "Record an inbound message")
    public ResponseEntity<ApiResponse<IntegrationMessage>> ingest(@PathVariable("id") Long connectorId,
                                                                    @RequestBody SendRequest req) {
        return ApiResponse.ok(service.recordInbound(connectorId, req.topic(), req.payloadJson(), req.externalRef()));
    }

    public record SendRequest(String topic, String payloadJson, String externalRef) {}
}
