package com.qms.module.qms.oot.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.oot.entity.OotRule;
import com.qms.module.qms.oot.entity.OotSignal;
import com.qms.module.qms.oot.service.OotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Phase 3 Block #2 — OOT endpoints.
 *
 *   GET  /qms/oot/rules
 *   POST /qms/oot/rules                     create / update (id in body)
 *   DELETE /qms/oot/rules/{id}
 *   POST /qms/oot/ingest                    LIMS entry point (observed value)
 *   GET  /qms/oot/signals?ruleId=&unack=
 *   POST /qms/oot/signals/{id}/ack
 */
@RestController
@RequestMapping("/api/v1/qms/oot")
@RequiredArgsConstructor
@Tag(name = "QMS · OOT (Out-of-Trend)")
@SecurityRequirement(name = "bearerAuth")
public class OotController {

    private final OotService service;

    // ── Rules ──

    @GetMapping("/rules")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<OotRule>>> listRules() {
        return ApiResponse.ok(service.listRules());
    }

    @PostMapping("/rules")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    @Operation(summary = "Create or update an OOT rule (id optional)")
    public ResponseEntity<ApiResponse<OotRule>> saveRule(@RequestBody OotRule req) {
        return ApiResponse.ok(service.saveRule(req));
    }

    @DeleteMapping("/rules/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','QA_MANAGER')")
    public ResponseEntity<ApiResponse<Void>> deleteRule(@PathVariable Long id) {
        service.deleteRule(id);
        return ApiResponse.noContent("Rule removed");
    }

    // ── Ingest ──

    @PostMapping("/ingest")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Submit an observed value; returns the fired signal or null.")
    public ResponseEntity<ApiResponse<OotSignal>> ingest(@RequestBody Map<String, Object> body) {
        String  product  = (String) body.get("productName");
        String  test     = (String) body.get("testName");
        String  batch    = (String) body.get("batchNumber");
        Object  obsRaw   = body.get("observedValue");
        BigDecimal obs   = obsRaw == null ? null : new BigDecimal(String.valueOf(obsRaw));
        @SuppressWarnings("unchecked")
        List<Object> hist = (List<Object>) body.getOrDefault("recentHistory", List.of());
        List<BigDecimal> history = hist.stream()
                .map(v -> new BigDecimal(String.valueOf(v))).toList();
        Object cusumRaw  = body.get("cumulativeCusum");
        BigDecimal cusum = cusumRaw == null ? null : new BigDecimal(String.valueOf(cusumRaw));
        return ApiResponse.ok(service.ingest(product, test, batch, obs, history, cusum));
    }

    // ── Signals ──

    @GetMapping("/signals")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<OotSignal>>> listSignals(
            @RequestParam(required = false) Long ruleId,
            @RequestParam(required = false, defaultValue = "false") boolean unack) {
        return ApiResponse.ok(service.listSignals(ruleId, unack));
    }

    @PostMapping("/signals/{id}/ack")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<OotSignal>> acknowledge(
            @PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        String narrative = body == null ? null : (String) body.get("narrative");
        Long oos         = body == null ? null : longOrNull(body.get("linkedOosId"));
        Long dev         = body == null ? null : longOrNull(body.get("linkedDeviationId"));
        Long capa        = body == null ? null : longOrNull(body.get("linkedCapaId"));
        return ApiResponse.ok(service.acknowledge(id, narrative, oos, dev, capa));
    }

    private static Long longOrNull(Object v) {
        return v == null ? null : Long.valueOf(String.valueOf(v));
    }
}
