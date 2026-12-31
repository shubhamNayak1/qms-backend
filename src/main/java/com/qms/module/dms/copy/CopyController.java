package com.qms.module.dms.copy;

import com.qms.common.response.ApiResponse;
import com.qms.common.response.PageResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import com.qms.module.dms.enums.DocumentCopyType;
import com.qms.module.dms.service.DocumentFiles;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** CopyService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
@Tag(name = "DMS copies", description = "Copy register, copy requests and the check behind the QR code")
public class CopyController {

    private final CopyService service;

    @PostMapping("/documents/{id}/copies")
    @Operation(summary = "Issue numbered copies", description = "Answers with the marked PDF, or with 204 for an electronic copy.")
    public ResponseEntity<byte[]> issue(@PathVariable Long id, @Valid @RequestBody CopyDtos.Issue body) { return pdf(service.issue(id, body)); }

    @GetMapping("/documents/{id}/copies")
    public ResponseEntity<ApiResponse<List<CopyDtos.Copy>>> ofDocument(@PathVariable Long id) { return ApiResponse.ok(service.ofDocument(id)); }

    @GetMapping("/copies")
    @Operation(summary = "Copy register", description = "show: open, recalled, overdue or closed")
    public ResponseEntity<ApiResponse<PageResponse<CopyDtos.Copy>>> register(
            @RequestParam(required = false) String show, @RequestParam(required = false) DocumentCopyType type,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.register(show, type, search, page, size));
    }

    @GetMapping("/copies/mine")
    public ResponseEntity<ApiResponse<List<CopyDtos.Copy>>> mine() { return ApiResponse.ok(service.mine()); }

    @GetMapping("/copies/counts")
    public ResponseEntity<ApiResponse<CopyDtos.Counts>> counts() { return ApiResponse.ok(service.counts()); }

    @GetMapping("/copies/{id}/history")
    public ResponseEntity<ApiResponse<List<CopyEvent>>> history(@PathVariable Long id) { return ApiResponse.ok(service.historyOf(id)); }

    @GetMapping("/copies/{id}/receipt/{stepId}")
    @Operation(summary = "Receipt to print and sign for one step of a copy")
    public ResponseEntity<byte[]> receipt(@PathVariable Long id, @PathVariable Long stepId) { return pdf(service.receipt(id, stepId)); }

    @GetMapping("/copies/{id}/file")
    @Operation(summary = "An electronic copy, for its keeper")
    public ResponseEntity<byte[]> open(@PathVariable Long id) { return pdf(service.open(id)); }

    @PostMapping("/copies/{id}/receive")
    public ResponseEntity<ApiResponse<CopyDtos.Copy>> receive(@PathVariable Long id) { return ApiResponse.ok(service.receive(id)); }

    @PostMapping("/copies/{id}/transfer")
    public ResponseEntity<ApiResponse<CopyDtos.Copy>> transfer(@PathVariable Long id, @Valid @RequestBody CopyDtos.Transfer body) {
        return ApiResponse.ok(service.transfer(id, body));
    }

    @PostMapping("/copies/{id}/recall")
    public ResponseEntity<ApiResponse<CopyDtos.Copy>> recall(@PathVariable Long id, @Valid @RequestBody CopyDtos.Recall body) {
        return ApiResponse.ok(service.recall(id, body));
    }

    @PostMapping("/copies/{id}/replace")
    public ResponseEntity<byte[]> replace(@PathVariable Long id, @Valid @RequestBody CopyDtos.Replace body) { return pdf(service.replace(id, body)); }

    @PostMapping("/copies/{id}/reprint")
    @Operation(summary = "Print the same copy again", description = "The number stays; every page says which reprint it is.")
    public ResponseEntity<byte[]> reprint(@PathVariable Long id, @Valid @RequestBody CopyDtos.Reprint body) { return pdf(service.reprint(id, body)); }

    @PostMapping("/copies/{id}/close")
    @Operation(summary = "The copy was returned, destroyed, lost or is void")
    public ResponseEntity<ApiResponse<CopyDtos.Copy>> close(@PathVariable Long id, @Valid @RequestBody CopyDtos.Close body) {
        return ApiResponse.ok(service.close(id, body));
    }

    @PostMapping("/documents/{id}/copy-requests")
    public ResponseEntity<ApiResponse<CopyDtos.Request>> ask(@PathVariable Long id, @Valid @RequestBody CopyDtos.Ask body) {
        return ApiResponse.ok(service.ask(id, body));
    }

    @GetMapping("/copy-requests")
    public ResponseEntity<ApiResponse<List<CopyDtos.Request>>> requests(@RequestParam(defaultValue = "false") boolean own) {
        return ApiResponse.ok(service.requests(own));
    }

    @PostMapping("/copy-requests/{id}/decline")
    public ResponseEntity<ApiResponse<CopyDtos.Request>> decline(@PathVariable Long id, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(service.decline(id, body.getReason()));
    }

    @GetMapping("/check")
    @Operation(summary = "Is this copy or version still current?", description = "The page behind the QR code: c = code of a copy, or d and v = document number and version.")
    public ResponseEntity<ApiResponse<CopyDtos.Check>> check(@RequestParam(required = false) String c,
                                                             @RequestParam(required = false) String d, @RequestParam(required = false) String v) {
        return ApiResponse.ok(c != null ? service.checkCopy(c) : service.checkDocument(d, v));
    }

    @GetMapping("/settings")
    public ResponseEntity<ApiResponse<DmsSettings.Rules>> settings() { return ApiResponse.ok(service.settings()); }

    @PutMapping("/settings")
    public ResponseEntity<ApiResponse<DmsSettings.Rules>> save(@Valid @RequestBody DmsSettings.Rules body) { return ApiResponse.ok(service.saveSettings(body)); }

    private static ResponseEntity<byte[]> pdf(CopyService.Issued i) {
        return i.file() == null ? ResponseEntity.noContent().build()
                : DocumentFiles.answer(i.file(), i.name(), "application/pdf", false, new HttpHeaders());
    }
}
