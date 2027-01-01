package com.qms.module.qms.duty;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/qms/{type}/{id}/duties")
@RequiredArgsConstructor
@Tag(name = "QMS · What a record still asks for")
@SecurityRequirement(name = "bearerAuth")
public class RecordDutyController {

    private final RecordDuties duties;

    @PostMapping("/{key}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Record that a notice was sent, a complaint was reported, a temporary change ended, or that no CAPA is needed")
    public ResponseEntity<ApiResponse<RecordDuties.Done>> done(@PathVariable QmsRecordType type, @PathVariable Long id,
                                                               @PathVariable RecordDuties.Key key, @RequestBody RecordDuties.Done body) {
        return ApiResponse.ok("Recorded", duties.done(type, id, key, body));
    }
}
