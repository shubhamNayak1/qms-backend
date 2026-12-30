package com.qms.module.dms.change;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.dto.request.ReasonRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import org.springframework.web.multipart.MultipartFile;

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
    public ResponseEntity<ApiResponse<ChangeDtos.Detail>> get(@PathVariable Long id) { return ApiResponse.ok(service.get(id)); }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ChangeDtos.View>> raise(@Valid @RequestPart("request") ChangeDtos.Raise body, @RequestPart(value = "files", required = false) List<MultipartFile> files) {
        return ApiResponse.ok("Request sent", service.raise(body, files));
    }

    @PostMapping(value = "/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ChangeDtos.View>> addFiles(@PathVariable Long id, @RequestPart("files") List<MultipartFile> files) { return ApiResponse.ok("Files added", service.addFiles(id, files)); }

    @GetMapping("/files/{fileId}")
    public ResponseEntity<byte[]> file(@PathVariable Long fileId) { return service.file(fileId); }

    @PostMapping("/{id}/question")
    @Operation(summary = "Ask the requester for more information")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> ask(@PathVariable Long id, @Valid @RequestBody ChangeDtos.Ask body) { return ApiResponse.ok("Question sent", service.ask(id, body.question())); }

    @PostMapping("/{id}/answer")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> answer(@PathVariable Long id, @Valid @RequestBody ChangeDtos.Answers body) { return ApiResponse.ok("Answer sent", service.answer(id, body.answer())); }

    @PostMapping("/{id}/defer")
    @Operation(summary = "Put the decision off until a day")
    public ResponseEntity<ApiResponse<ChangeDtos.View>> defer(@PathVariable Long id, @Valid @RequestBody ChangeDtos.Defer body) { return ApiResponse.ok("Request put off", service.defer(id, body)); }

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
