package com.qms.module.qms.documents;

import com.qms.common.product.PartOf;
import com.qms.common.product.Product;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** RecordDocumentService checks who may see and change what. */
@RestController
@RequestMapping("/api/v1/qms/record-documents")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@PartOf({Product.QMS, Product.DMS})
public class RecordDocumentController {

    private final RecordDocumentService service;

    public record Add(@NotNull QmsRecordType recordType, @NotNull Long recordId, @NotNull(message = "Choose a document") Long documentId) {}
    public record End(@NotBlank(message = "Enter a reason") @Size(max = 400, message = "The reason can have up to 400 characters") String reason) {}

    @GetMapping
    public ResponseEntity<ApiResponse<RecordDocumentService.Of>> of(@RequestParam QmsRecordType recordType, @RequestParam Long recordId) { return ApiResponse.ok(service.of(recordType, recordId)); }

    @GetMapping("/of-document/{documentId}")
    public ResponseEntity<ApiResponse<List<RecordDocumentService.RecordView>>> recordsOf(@PathVariable Long documentId) { return ApiResponse.ok(service.recordsOf(documentId)); }

    @PostMapping
    public ResponseEntity<ApiResponse<RecordDocumentService.Of>> add(@Valid @RequestBody Add body) { return ApiResponse.ok(service.add(body.recordType(), body.recordId(), body.documentId())); }

    @PostMapping("/{id}/end")
    public ResponseEntity<ApiResponse<RecordDocumentService.Of>> end(@PathVariable Long id, @Valid @RequestBody End body) { return ApiResponse.ok(service.end(id, body.reason())); }
}
