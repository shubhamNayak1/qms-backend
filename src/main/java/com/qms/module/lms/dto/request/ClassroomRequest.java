package com.qms.module.lms.dto.request;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class ClassroomRequest {

    @NotBlank @Size(max = 64)
    private String code;

    @NotBlank @Size(max = 200)
    private String name;

    @Size(max = 300)
    private String location;

    @NotNull @Min(1) @Max(1000)
    private Integer capacity;

    @Size(max = 2000)
    private String equipment;

    @Size(max = 2000)
    private String description;

    private Boolean isActive;
}
