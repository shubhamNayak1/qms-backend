package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ReasonRequest {
    @NotBlank(message = "A reason is required")
    @Size(max = 1000, message = "The reason must not exceed 1000 characters")
    private String reason;
}
