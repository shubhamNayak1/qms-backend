package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ChangeOwnerRequest {
    @NotNull(message = "Choose the new owner")
    private Long ownerId;
    @jakarta.validation.constraints.NotBlank(message = "Write why the owner changes")
    @jakarta.validation.constraints.Size(max = 500)
    private String reason;
}
