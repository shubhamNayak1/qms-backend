package com.qms.module.qms.savedview.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class QmsSavedViewRequest {
    @NotBlank
    private String name;
    @NotBlank
    private String moduleKey;
    /** PRIVATE / DEPT / GLOBAL — default PRIVATE if omitted. */
    private String scope;
    /** Opaque JSON object. Validated as "starts with {" at the DB. */
    private String filtersJson;
    private Boolean isDefault;
}
