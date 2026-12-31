package com.qms.module.qms.investigation;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.qms.common.access.QmsAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** /api/v1/qms/{deviation|incident|market-complaint|capa}/{id}/investigation. Who may read the record is checked by QmsRecordViewInterceptor. */
@RestController
@RequestMapping("/api/v1/qms")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class InvestigationController {

    private final InvestigationService service;

    @GetMapping("/{type}/{id}/investigation")
    public ResponseEntity<ApiResponse<InvestigationService.View>> get(@PathVariable String type, @PathVariable Long id) {
        return ApiResponse.ok(service.get(typeOf(type), id));
    }

    @PutMapping("/{type}/{id}/investigation")
    public ResponseEntity<ApiResponse<InvestigationService.View>> save(@PathVariable String type, @PathVariable Long id, @RequestBody InvestigationService.Input in) {
        return ApiResponse.ok(service.save(typeOf(type), id, in));
    }

    @PostMapping("/{type}/{id}/investigation/complete")
    public ResponseEntity<ApiResponse<InvestigationService.View>> complete(@PathVariable String type, @PathVariable Long id) {
        return ApiResponse.ok(service.complete(typeOf(type), id));
    }

    /** Names to build a team from; not everyone here may read the user list. */
    @GetMapping("/investigators")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> people() { return ApiResponse.ok(service.people()); }

    private static QmsRecordType typeOf(String slug) {
        QmsRecordType t = QmsAccess.typeOf(slug);
        if (t == null) throw AppException.notFound("Record type", slug);
        return t;
    }
}
