package com.qms.module.dms.importer;

import com.qms.common.response.ApiResponse;
import com.qms.module.dms.service.DocumentFiles;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/** ImportService checks the DMS permissions. */
@RestController
@RequestMapping("/api/v1/dms/import")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class ImportController {

    private final ImportService service;

    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return DocumentFiles.answer(service.template(), "Document list.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", false, new HttpHeaders());
    }

    /** Only the names of the files are sent here, not the files. */
    @PostMapping(value = "/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ImportService.Result>> check(@RequestPart("list") MultipartFile list, @RequestParam(value = "names", required = false) String[] names) {
        return ApiResponse.ok(service.check(list, names == null ? Set.of() : new LinkedHashSet<>(Arrays.asList(names))));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ImportService.Result>> run(@RequestPart("list") MultipartFile list, @RequestPart(value = "files", required = false) List<MultipartFile> files,
                                                                 @RequestParam(defaultValue = "false") boolean allowDuplicates) {
        return ApiResponse.ok(service.run(list, files == null ? List.of() : files, allowDuplicates));
    }
}
