package com.qms.module.lms.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class ClassroomResponse {
    private Long          id;
    private String        code;
    private String        name;
    private String        location;
    private Integer       capacity;
    private String        equipment;
    private String        description;
    private Boolean       isActive;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String        createdBy;
}
