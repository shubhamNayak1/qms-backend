package com.qms.module.dms.relation;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** RelationService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/documents/{id}/relations")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class RelationController {

    private final RelationService service;

    @GetMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> of(@PathVariable Long id) {
        return ApiResponse.ok(Map.of("mayAdd", service.mayRelate(id), "relations", service.of(id), "mayCheck", service.mayCheck(id), "checks", service.checksOf(id)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<List<RelationService.View>>> add(@PathVariable Long id, @Valid @RequestBody RelationService.Add body) { return ApiResponse.ok("Relation added", service.add(id, body)); }

    @PostMapping("/checks/{checkId}")
    public ResponseEntity<ApiResponse<List<RelationService.CheckView>>> check(@PathVariable Long id, @PathVariable Long checkId, @Valid @RequestBody RelationService.Checked body) {
        return ApiResponse.ok("Check saved", service.check(id, checkId, body));
    }

    @PostMapping("/{relationId}/end")
    public ResponseEntity<ApiResponse<List<RelationService.View>>> end(@PathVariable Long id, @PathVariable Long relationId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok("Relation ended", service.end(id, relationId, body.getReason()));
    }
}
