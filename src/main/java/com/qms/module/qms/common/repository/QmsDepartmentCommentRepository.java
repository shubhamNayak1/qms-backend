package com.qms.module.qms.common.repository;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.entity.QmsDepartmentComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface QmsDepartmentCommentRepository
        extends JpaRepository<QmsDepartmentComment, Long> {

    /** Record screen: voided rows included. */
    List<QmsDepartmentComment> findAllByRecordTypeAndRecordIdOrderByCreatedAtAsc(
            com.qms.common.enums.QmsRecordType recordType, Long recordId);

    List<QmsDepartmentComment> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByCreatedAtAsc(
            QmsRecordType recordType, Long recordId);

    Optional<QmsDepartmentComment> findByIdAndIsDeletedFalse(Long id);

    Optional<QmsDepartmentComment> findFirstByRecordTypeAndRecordIdAndDepartmentIdAndIsDeletedFalse(
            QmsRecordType recordType, Long recordId, Long departmentId);

    List<QmsDepartmentComment> findAllByStatusAndIsDeletedFalse(String status);

    long countByRecordTypeAndRecordIdAndStatusAndIsDeletedFalse(
            QmsRecordType recordType, Long recordId, String status);
}
