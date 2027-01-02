package com.qms.module.qms.common.controller;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.response.ApiResponse;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.entity.QmsRecordAttachment;
import com.qms.module.qms.common.repository.QmsRecordAttachmentRepository;
import com.qms.module.user.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Generic local-file attachment endpoint (Round-2 A1).
 *
 *  POST   /api/v1/qms/attachments/upload          — store a local file blob
 *  GET    /api/v1/qms/attachments/{id}/metadata   — JSON metadata
 *  GET    /api/v1/qms/attachments/{id}/download   — stream the raw bytes
 *
 * Files are capped at 10 MB to keep the qms_record_attachments table small.
 * Beyond that, the user should check the file into DMS first and reference
 * the DMS document id from the QMS record instead.
 */
@RestController
@RequestMapping("/api/v1/qms/attachments")
@RequiredArgsConstructor
@Tag(name = "QMS Attachments", description = "Round-2 A1 — local file upload alongside the DMS link slot")
public class QmsRecordAttachmentController {

    private static final long MAX_BYTES = 10L * 1024 * 1024; // 10 MB
    // Keep in step with ATTACHMENT_ACCEPT in the frontend (qmsConstants.js).
    private static final Set<String> ALLOWED = Set.of(
            "pdf", "doc", "docx", "xls", "xlsx", "csv", "txt", "jpg", "jpeg", "png", "gif", "bmp");

    private final QmsRecordAttachmentRepository repository;
    private final OrgSecurityService orgSecurity;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final com.qms.module.qms.common.service.QmsRecordLookupService records;
    private final com.qms.module.qms.common.service.QmsRecordGuard recordGuard;
    private final RecordChangeLogService changeLog;

    /** A record's files follow the record: whoever may open it may open them. */
    private void requireView(QmsRecordType type, Long recordId) {
        if (recordId != null && type != null && com.qms.module.qms.common.access.QmsAction.covers(type)) access.requireView(records.findByTypeAndId(type, recordId));
    }

    /** Closed for good. A CAPA whose effectiveness is still being checked takes evidence. */
    static boolean takesNoMoreFiles(QmsStatus at) {
        return at == QmsStatus.CLOSED || at == QmsStatus.CANCELLED
                || at == QmsStatus.DEVIATION_SPAWNED || at == QmsStatus.EFFECTIVENESS_VERIFIED || at == QmsStatus.EFFECTIVENESS_FAILED;
    }

    /** Some browsers send the whole path; keep the name only. */
    public static String plainName(String original) {
        String name = original == null ? "" : original.substring(
                Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1).trim();
        if (name.isEmpty()) throw AppException.badRequest("The file has no name.");
        if (name.length() > 255) throw AppException.badRequest("The file name is too long (255 characters at most).");
        return name;
    }

    public static void requireAllowedType(String fileName) {
        String ext = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!fileName.contains(".") || !ALLOWED.contains(ext)) {
            throw AppException.badRequest(
                    "This file type can't be attached. Use PDF, Word, Excel, CSV, text or an image (JPG, PNG, GIF, BMP).");
        }
    }

    @Transactional
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Upload a local file as a QMS record attachment")
    public ResponseEntity<ApiResponse<Map<String, Object>>> upload(
            @RequestPart("file") MultipartFile file,
            // Round-3 R2: @RequestPart on plain string fields fails when the
            // client posts FormData without an explicit Content-Type per part
            // (which is the browser default). Switching to @RequestParam lets
            // Spring extract them from multipart text parts the same way it
            // does for traditional form posts.
            @RequestParam(value = "recordType", required = false) String recordType,
            @RequestParam(value = "recordId", required = false) String recordIdStr) {
        if (file == null || file.isEmpty()) {
            throw AppException.badRequest("No file supplied.");
        }
        if (file.getSize() > MAX_BYTES) {
            throw AppException.badRequest(
                    "File is " + (file.getSize() / 1024 / 1024)
                    + " MB — limit is 10 MB. Check the file into DMS first and reference its document id instead.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw AppException.badRequest("Failed to read uploaded file: " + e.getMessage());
        }

        String fileName = plainName(file.getOriginalFilename());
        requireAllowedType(fileName);

        // Every file belongs to a record, so the record must exist first.
        if (recordType == null || recordType.isBlank() || recordIdStr == null || recordIdStr.isBlank()) {
            throw AppException.badRequest("Save the record first, then attach the file to it.");
        }
        QmsRecordType type;
        try {
            type = QmsRecordType.valueOf(recordType);
        } catch (IllegalArgumentException e) {
            throw AppException.badRequest("Unknown record type: " + recordType);
        }
        Long recordId;
        try {
            recordId = Long.valueOf(recordIdStr);
        } catch (NumberFormatException e) {
            throw AppException.badRequest("Invalid record id: " + recordIdStr);
        }

        recordGuard.requireNotSystemAccount();
        QmsRecord record = records.findByTypeAndId(type, recordId);
        access.requireView(record);
        if (takesNoMoreFiles(record.getStatus())) {
            throw AppException.badRequest("This record is finished, so files can no longer be added to it.");
        }

        User actor = orgSecurity.currentUser().orElse(null);
        QmsRecordAttachment att = QmsRecordAttachment.builder()
                .recordType(type)
                .recordId(recordId)
                .fileName(fileName)
                .contentType(file.getContentType())
                .sizeBytes((long) bytes.length)
                .data(bytes)
                .uploadedById(actor != null ? actor.getId() : null)
                .uploadedByName(actor != null ? actor.getFullName() : null)
                .build();
        QmsRecordAttachment saved = repository.save(att);
        changeLog.logOne(type.name(), recordId, record.getRecordNumber(), "attachment", "Attachment",
                null, fileName, RecordChangeLog.ChangeKind.ATTACHMENT, null, null);

        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.getId());
        // The ref string callers should store on the parent record. The
        // resolver in ChangeControlService recognises this prefix.
        out.put("attachmentRef", "QMS-ATT-" + saved.getId());
        out.put("fileName",      saved.getFileName());
        out.put("contentType",   saved.getContentType());
        out.put("sizeBytes",     saved.getSizeBytes());
        out.put("uploadedAt",    saved.getUploadedAt());
        out.put("uploadedBy",    saved.getUploadedByName());
        return ApiResponse.ok("Uploaded", out);
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List attachments for a record (Round-2 H4 stage panel)")
    public ResponseEntity<ApiResponse<java.util.List<Map<String, Object>>>> list(
            @RequestParam String recordType,
            @RequestParam Long recordId) {
        QmsRecordType type;
        try {
            type = QmsRecordType.valueOf(recordType);
        } catch (IllegalArgumentException e) {
            throw AppException.badRequest("Unknown record type: " + recordType);
        }
        requireView(type, recordId);
        java.util.List<Map<String, Object>> rows = repository
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByUploadedAtAsc(type, recordId)
                .stream()
                .map(a -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", a.getId());
                    m.put("fileName", a.getFileName());
                    m.put("contentType", a.getContentType());
                    m.put("sizeBytes", a.getSizeBytes());
                    m.put("uploadedAt", a.getUploadedAt());
                    m.put("uploadedBy", a.getUploadedByName());
                    m.put("originNumber", a.getOriginNumber());
                    m.put("attachmentRef", "QMS-ATT-" + a.getId());
                    return m;
                })
                .toList();
        return ApiResponse.ok(rows);
    }

    @GetMapping("/{id}/metadata")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get attachment metadata")
    public ResponseEntity<ApiResponse<Map<String, Object>>> metadata(@PathVariable Long id) {
        QmsRecordAttachment a = repository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Attachment not found: " + id));
        requireView(a.getRecordType(), a.getRecordId());
        Map<String, Object> out = new HashMap<>();
        out.put("id", a.getId());
        out.put("fileName",    a.getFileName());
        out.put("contentType", a.getContentType());
        out.put("sizeBytes",   a.getSizeBytes());
        out.put("uploadedAt",  a.getUploadedAt());
        out.put("uploadedBy",  a.getUploadedByName());
        out.put("attachmentRef", "QMS-ATT-" + a.getId());
        return ApiResponse.ok(out);
    }

    @GetMapping("/{id}/download")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Download attachment bytes")
    public ResponseEntity<byte[]> download(@PathVariable Long id) {
        QmsRecordAttachment a = repository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("Attachment not found: " + id));
        requireView(a.getRecordType(), a.getRecordId());
        com.qms.module.audit.download.HandedOutFiles.about(com.qms.common.enums.AuditModule.valueOf(a.getRecordType().name()),
                records.findByTypeAndId(a.getRecordType(), a.getRecordId()).getClass().getSimpleName(), a.getRecordId(),
                records.findByTypeAndId(a.getRecordType(), a.getRecordId()).getRecordNumber());
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(a.getContentType() != null
                ? MediaType.parseMediaType(a.getContentType())
                : MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(org.springframework.http.ContentDisposition
                .attachment().filename(a.getFileName(), StandardCharsets.UTF_8).build());
        headers.setContentLength(a.getSizeBytes());
        return new ResponseEntity<>(a.getData(), headers, org.springframework.http.HttpStatus.OK);
    }
}
