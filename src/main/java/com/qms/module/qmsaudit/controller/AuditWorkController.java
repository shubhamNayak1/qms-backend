package com.qms.module.qmsaudit.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.register.QualityFiles;
import com.qms.module.qmsaudit.entity.AuditCheck;
import com.qms.module.qmsaudit.service.AuditWorkService;
import com.qms.common.product.ClientStaffOnly;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/qms-audits")
@RequiredArgsConstructor
@Tag(name = "QMS Audits · Checklist, files and report")
@SecurityRequirement(name = "bearerAuth")
public class AuditWorkController {

    private static final String READERS  = "hasAnyRole('SUPER_ADMIN','QA_MANAGER','AUDITOR','QA_ENGINEER') or @orgSecurity.isCurrentUserQaHead() or hasAuthority('AUDIT_VIEW')";
    private static final String AUDITORS = "hasAnyRole('SUPER_ADMIN','QA_MANAGER','AUDITOR') or @orgSecurity.isCurrentUserQaHead()";

    private final AuditWorkService service;

    public record Note(String text) {}

    @GetMapping("/{auditId}/checklist")
    @PreAuthorize(READERS)
    public ResponseEntity<ApiResponse<List<AuditCheck>>> checklist(@PathVariable Long auditId) { return ApiResponse.ok(service.checklist(auditId)); }

    @PostMapping("/{auditId}/checklist")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<List<AuditCheck>>> add(@PathVariable Long auditId, @RequestBody AuditWorkService.NewQuestions in) {
        return ApiResponse.created("Questions added", service.add(auditId, in));
    }

    @PutMapping("/checklist/{id}")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditCheck>> answer(@PathVariable Long id, @RequestBody AuditWorkService.Answer in) { return ApiResponse.ok("Answer saved", service.answer(id, in)); }

    @PostMapping("/checklist/{id}/take-off")
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<AuditCheck>> takeOff(@PathVariable Long id, @RequestBody Note note) { return ApiResponse.ok("Question taken off", service.takeOff(id, note.text())); }

    @GetMapping("/{auditId}/files")
    @PreAuthorize(READERS)
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> files(@PathVariable Long auditId) { return ApiResponse.ok(service.files(auditId)); }

    @PostMapping(value = "/{auditId}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(AUDITORS)
    @ClientStaffOnly
    public ResponseEntity<ApiResponse<Map<String, Object>>> addFile(@PathVariable Long auditId, @RequestPart("file") MultipartFile file) {
        return ApiResponse.created("File added", service.addFile(auditId, file));
    }

    @GetMapping("/{auditId}/files/{fileId}")
    @PreAuthorize(READERS)
    public ResponseEntity<byte[]> file(@PathVariable Long auditId, @PathVariable Long fileId) { about(auditId); return send(service.file(auditId, fileId), MediaType.APPLICATION_OCTET_STREAM); }

    @GetMapping("/{auditId}/report.pdf")
    @PreAuthorize(READERS)
    public ResponseEntity<byte[]> pdf(@PathVariable Long auditId) { about(auditId); return send(service.pdf(auditId), MediaType.APPLICATION_PDF); }

    private static void about(Long auditId) {
        com.qms.module.audit.download.HandedOutFiles.about(com.qms.common.enums.AuditModule.QMS_AUDIT, "AuditSchedule", auditId, "audit " + auditId);
    }

    private static ResponseEntity<byte[]> send(QualityFiles.Download d, MediaType type) {
        return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(d.name(), StandardCharsets.UTF_8).build().toString()).body(d.data());
    }
}
