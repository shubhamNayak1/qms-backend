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
        String getOriginNumber();
    }

    /** Copies inside the database: a file can be 10 MB. Files that came along before are left out. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(nativeQuery = true, value = """
            INSERT INTO qms_record_attachments (record_type, record_id, file_name, content_type, size_bytes, data, uploaded_by_id, uploaded_by_name, uploaded_at, is_deleted, copied_from_id, origin_number)
            SELECT :toType, :toId, a.file_name, a.content_type, a.size_bytes, a.data, a.uploaded_by_id, a.uploaded_by_name, a.uploaded_at, FALSE, a.id, :number
              FROM qms_record_attachments a WHERE a.id = :fileId
               AND NOT EXISTS (SELECT 1 FROM qms_record_attachments c WHERE c.record_type = :toType AND c.record_id = :toId AND c.copied_from_id = a.id AND NOT c.is_deleted)""")
    int copy(@org.springframework.data.repository.query.Param("fileId") Long fileId, @org.springframework.data.repository.query.Param("toType") String toType,
             @org.springframework.data.repository.query.Param("toId") Long toId, @org.springframework.data.repository.query.Param("number") String number);

    /** Takes back the copies that came from a record which is not the source any more; the files stay in that record. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE QmsRecordAttachment a SET a.isDeleted = true, a.deletedAt = :now WHERE a.recordType = :type AND a.recordId = :id "
            + "AND a.isDeleted = false AND a.copiedFromId IS NOT NULL AND a.originNumber <> :keep")
    int withdrawCopies(@org.springframework.data.repository.query.Param("type") QmsRecordType type, @org.springframework.data.repository.query.Param("id") Long id,
                       @org.springframework.data.repository.query.Param("keep") String keep, @org.springframework.data.repository.query.Param("now") java.time.LocalDateTime now);

    List<Info> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByUploadedAtAsc(
            QmsRecordType recordType, Long recordId);

    long countByRecordTypeAndRecordIdAndIsDeletedFalse(QmsRecordType recordType, Long recordId);
}
