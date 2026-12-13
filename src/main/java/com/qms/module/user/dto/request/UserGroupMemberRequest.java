package com.qms.module.user.dto.request;

import jakarta.validation.constraints.*;
import lombok.Data;

@Data
public class UserGroupMemberRequest {

    @NotNull
    private Long userId;

    /** MEMBER (default) or LEAD. */
    @Pattern(regexp = "MEMBER|LEAD")
    private String roleInGroup;
}
