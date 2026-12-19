package com.qms.module.qms.savedview.dto;

import com.qms.module.qms.savedview.entity.QmsSavedView;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class QmsSavedViewResponse {
    private Long          id;
    private String        name;
    private String        moduleKey;
    private String        scope;
    private Long          deptId;
    private Long          ownerUserId;
    private String        filtersJson;
    private Boolean       isDefault;
    /** Switched off by its owner: kept and listed for them, can be enabled again. */
    private boolean       disabled;
    private LocalDateTime updatedAt;

    public static QmsSavedViewResponse from(QmsSavedView v) {
        return QmsSavedViewResponse.builder()
                .id(v.getId())
                .name(v.getName())
                .moduleKey(v.getModuleKey())
                .scope(v.getScope())
                .deptId(v.getDeptId())
                .ownerUserId(v.getOwnerUserId())
                .filtersJson(v.getFiltersJson())
                .isDefault(v.getIsDefault())
                .disabled(Boolean.TRUE.equals(v.getIsDeleted()))
                .updatedAt(v.getUpdatedAt())
                .build();
    }
}
