package com.qms.module.qms.common.dto.response;

import com.qms.module.qms.common.entity.QmsAttachmentVersion;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class QmsAttachmentVersionResponse {
    private Long          id;
    private Long          attachmentRowId;
    private Integer       versionNo;
    private String        attachmentRef;
    private String        attachmentNote;
    private Long          uploadedById;
    private String        uploadedByName;
    private LocalDateTime uploadedAt;

    public static QmsAttachmentVersionResponse from(QmsAttachmentVersion v) {
        return QmsAttachmentVersionResponse.builder()
                .id(v.getId())
                .attachmentRowId(v.getAttachmentRowId())
                .versionNo(v.getVersionNo())
                .attachmentRef(v.getAttachmentRef())
                .attachmentNote(v.getAttachmentNote())
                .uploadedById(v.getUploadedById())
                .uploadedByName(v.getUploadedByName())
                .uploadedAt(v.getUploadedAt())
                .build();
    }
}
