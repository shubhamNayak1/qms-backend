package com.qms.module.qms.common.repository;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsRecordAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface QmsRecordAttachmentRepository extends JpaRepository<QmsRecordAttachment, Long> {

    Optional<QmsRecordAttachment> findByIdAndIsDeletedFalse(Long id);

    /** What a list shows: everything but the file itself, which can be 10 MB a row. */
    interface Info {
        Long getId();
        String getFileName();
        String getContentType();
        Long getSizeBytes();
        java.time.LocalDateTime getUploadedAt();
        String getUploadedByName();
    }

    List<Info> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByUploadedAtAsc(
            QmsRecordType recordType, Long recordId);

    long countByRecordTypeAndRecordIdAndIsDeletedFalse(QmsRecordType recordType, Long recordId);
}
