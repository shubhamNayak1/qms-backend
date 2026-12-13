package com.qms.module.user.dto.request;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class UserGroupRequest {

    @NotBlank @Size(max = 64)
    private String code;

    @NotBlank @Size(max = 200)
    private String name;

    @Size(max = 2000)
    private String description;

    @Size(max = 80)
    private String purpose;

    private Boolean isActive;
}
