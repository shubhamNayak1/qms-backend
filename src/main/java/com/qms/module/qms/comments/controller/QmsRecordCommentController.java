package com.qms.module.qms.comments.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.qms.comments.entity.QmsRecordComment;
import com.qms.module.qms.comments.service.QmsRecordCommentService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Block #26 — unified record-comment endpoints. One controller serves
 * every QMS record type; the recordType path segment carries the enum
 * (CAPA / DEVIATION / INCIDENT / CHANGE_CONTROL / MARKET_COMPLAINT …).
 */
@RestController
@RequestMapping("/api/v1/qms/{recordType}/{recordId}/comments")
@RequiredArgsConstructor
@Tag(name = "QMS · record comments")
@SecurityRequirement(name = "bearerAuth")
public class QmsRecordCommentController {

    private final QmsRecordCommentService service;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<QmsRecordComment>>> list(
            @PathVariable String recordType,
            @PathVariable Long   recordId) {
        return ApiResponse.ok(service.list(recordType, recordId));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<QmsRecordComment>> post(
            @PathVariable String recordType,
            @PathVariable Long   recordId,
            @RequestBody  Map<String, Object> body) {
        String html     = (String) body.get("htmlBody");
        Long   parentId = body.get("parentId") == null ? null
                : Long.valueOf(String.valueOf(body.get("parentId")));
        QmsRecordComment.Visibility visibility;
        try {
            visibility = body.get("visibility") == null
                    ? QmsRecordComment.Visibility.EXTERNAL
                    : QmsRecordComment.Visibility.valueOf(String.valueOf(body.get("visibility")).toUpperCase());
        } catch (IllegalArgumentException ex) {
            visibility = QmsRecordComment.Visibility.EXTERNAL;
        }
        return ApiResponse.ok(service.post(recordType, recordId, parentId, html, visibility));
    }

    @DeleteMapping("/{commentId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long commentId) {
        service.delete(commentId);
        return ApiResponse.noContent("Comment removed");
    }
}
