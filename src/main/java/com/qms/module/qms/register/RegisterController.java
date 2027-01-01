package com.qms.module.qms.register;

import com.qms.common.response.ApiResponse;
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
@RequestMapping("/api/v1/qms/registers")
@RequiredArgsConstructor
@PreAuthorize("@registers.sees()")
@Tag(name = "QMS · Quality registers", description = "Counts, files, history and printouts of the seven registers")
@SecurityRequirement(name = "bearerAuth")
public class RegisterController {

    private final RegisterService service;
    private final RegisterCapa    capas;

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<Map<String, Map<String, Object>>>> overview() { return ApiResponse.ok(service.overview()); }

    @GetMapping("/people")
    public ResponseEntity<ApiResponse<List<String>>> people() { return ApiResponse.ok(service.people()); }

    @GetMapping("/capa-people")
    public ResponseEntity<ApiResponse<List<RegisterCapa.Person>>> capaPeople() { return ApiResponse.ok(capas.people()); }

    @GetMapping("/{key}/{id}/files")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> files(@PathVariable String key, @PathVariable Long id) {
        return ApiResponse.ok(service.files(Register.of(key), id));
    }

    @PostMapping(value = "/{key}/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<Map<String, Object>>> addFile(@PathVariable String key, @PathVariable Long id, @RequestPart("file") MultipartFile file) {
        return ApiResponse.created("File added", service.addFile(Register.of(key), id, file));
    }

    @GetMapping("/files/{fileId}")
    public ResponseEntity<byte[]> file(@PathVariable Long fileId) { return send(service.file(fileId), MediaType.APPLICATION_OCTET_STREAM); }

    @GetMapping("/{key}/{id}/history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> history(@PathVariable String key, @PathVariable Long id) {
        return ApiResponse.ok(service.history(Register.of(key), id));
    }

    @GetMapping("/{key}/{id}/report.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String key, @PathVariable Long id) { return send(service.pdf(Register.of(key), id), MediaType.APPLICATION_PDF); }

    private static ResponseEntity<byte[]> send(RegisterService.Download d, MediaType type) {
        return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(d.name(), StandardCharsets.UTF_8).build().toString()).body(d.data());
    }
}
