package com.qms.module.dms.change;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** ChangeService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/changes")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "DMS changes", description = "Requests to create, change or retire a document")
public class ChangeController {

    private final ChangeService service;

    @GetMapping
    @Operation(summary = "Change requests, newest first", description = "show: todo, open, closed or all")
    public ResponseEntity<ApiResponse<List<ChangeDtos.View>>> list(@RequestParam(required = false) String show, @RequestParam(required = false) String docNumber) {
        return ApiResponse.ok(service.list(show, docNumber));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping
    public ResponseEntity<ApiResponse<ChangeDtos.View>> raise(@Valid @RequestBody ChangeDtos.Raise body) { return ApiResponse.ok("Request sent", service.raise(body)); }

    @PutMapping("/{id}/impact")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> assess(@PathVariable Long id, @Valid @RequestBody ChangeDtos.Assess body) { return ApiResponse.ok("Assessment saved", service.assess(id, body)); }

    @PostMapping("/{id}/decision")
    @Operation(summary = "Accept or decline", description = "Accepting a request to retire makes the document obsolete.")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> decide(@PathVariable Long id, @Valid @RequestBody ChangeDtos.Decide body) { return ApiResponse.ok("Decision saved", service.decide(id, body)); }

    @PostMapping("/items/{itemId}/finish")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> finishItem(@PathVariable Long itemId, @Valid @RequestBody ChangeDtos.Note body) { return ApiResponse.ok("Action finished", service.finishItem(itemId, body)); }

    @PostMapping("/{id}/finish")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> finish(@PathVariable Long id, @Valid @RequestBody ReasonRequest body) { return ApiResponse.ok("Request closed", service.finish(id, body.getReason())); }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> cancel(@PathVariable Long id, @Valid @RequestBody ReasonRequest body) { return ApiResponse.ok("Request cancelled", service.cancel(id, body.getReason())); }
}
