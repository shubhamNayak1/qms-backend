package com.qms.module.user.dto.response;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class UserGroupResponse {

    private Long          id;
    private String        code;
    private String        name;
    private String        description;
    private String        purpose;
    private Boolean       isActive;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private String        createdBy;
    private int           memberCount;
    private List<MemberSummary> members;

    @Data
    @Builder
    public static class MemberSummary {
        private Long          id;
        private Long          userId;
        private String        username;
        private String        fullName;
        private String        roleInGroup;
        private LocalDateTime addedAt;
        private String        addedBy;
    }
}
