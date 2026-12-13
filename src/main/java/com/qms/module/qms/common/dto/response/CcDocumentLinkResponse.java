package com.qms.module.qms.common.dto.response;

import com.qms.module.qms.common.entity.QmsCcDocumentLink;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class CcDocumentLinkResponse {
    private Long id;
    private Long changeControlId;
    private Long documentId;
    private String documentNumber;
    private String documentTitle;
    private String linkedByName;
    private LocalDateTime linkedAt;

    public static CcDocumentLinkResponse from(QmsCcDocumentLink l) {
        return CcDocumentLinkResponse.builder()
                .id(l.getId())
                .changeControlId(l.getChangeControlId())
                .documentId(l.getDocumentId())
                .documentNumber(l.getDocumentNumber())
                .documentTitle(l.getDocumentTitle())
                .linkedByName(l.getLinkedByName())
                .linkedAt(l.getLinkedAt())
                .build();
    }
}
