package com.qms.module.qms.capa.ec.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.capa.ec.dto.CapaEcAnswerRequest;
import com.qms.module.qms.capa.ec.dto.CapaEcAnswerResponse;
import com.qms.module.qms.capa.ec.entity.CapaEcQuestion;
import com.qms.module.qms.capa.ec.service.CapaEcService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/qms/capa/ec")
@RequiredArgsConstructor
@Tag(name = "CAPA Effectiveness Check Questionnaire",
     description = "12-point EC questionnaire — read master list and upsert answers per assessment cycle")
@SecurityRequirement(name = "bearerAuth")
public class CapaEcController {

    private final CapaEcService ecService;

    @GetMapping("/questions")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active EC questions (sorted)")
    public ResponseEntity<ApiResponse<List<CapaEcQuestion>>> questions() {
        return ApiResponse.ok(ecService.questions());
    }

    @GetMapping("/answers")
    @PreAuthorize("@qmsRecordGate.mayOpenAssessment(#assessmentId)")
    @Operation(summary = "List answers for an assessment cycle (missing questions returned with answer=null)")
    public ResponseEntity<ApiResponse<List<CapaEcAnswerResponse>>> answers(
            @RequestParam Long assessmentId) {
        return ApiResponse.ok(ecService.answers(assessmentId));
    }

    @PostMapping("/answers")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Upsert one EC answer for an assessment cycle")
    public ResponseEntity<ApiResponse<CapaEcAnswerResponse>> upsert(
            @RequestParam Long assessmentId,
            @Valid @RequestBody CapaEcAnswerRequest req) {
        return ApiResponse.ok("EC answer saved", ecService.upsert(assessmentId, req));
    }

    @GetMapping("/complete")
    @PreAuthorize("@qmsRecordGate.mayOpenAssessment(#assessmentId)")
    @Operation(summary = "True when every active question has an answer on this assessment cycle")
    public ResponseEntity<ApiResponse<Boolean>> complete(
            @RequestParam Long assessmentId) {
        return ApiResponse.ok(ecService.isComplete(assessmentId));
    }
}
