package com.qms.module.qms.common.dto.response;

import com.qms.module.qms.common.entity.QmsEsignature;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class QmsEsignatureResponse {
    private Long id;
    private Long userId;
    private String userName;
    private String userFullName;
    private String recordType;
    private Long recordId;
    private String recordNumber;
    private String action;
    private String targetStatus;
    private String meaning;
    private String reason;
    private String ipAddress;
    private LocalDateTime signedAt;

    public static QmsEsignatureResponse from(QmsEsignature s) {
        return QmsEsignatureResponse.builder()
                .id(s.getId())
                .userId(s.getUserId())
                .userName(s.getUserName())
                .userFullName(s.getUserFullName())
                .recordType(s.getRecordType())
                .recordId(s.getRecordId())
                .recordNumber(s.getRecordNumber())
                .action(s.getAction())
                .targetStatus(s.getTargetStatus())
                .meaning(s.getMeaning())
                .reason(s.getReason())
                .ipAddress(s.getIpAddress())
                .signedAt(s.getSignedAt())
                .build();
    }
}
