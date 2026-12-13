package com.qms.module.qms.comments.repository;

import com.qms.module.qms.comments.entity.QmsRecordComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QmsRecordCommentRepository extends JpaRepository<QmsRecordComment, Long> {

    List<QmsRecordComment> findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByPostedAtAsc(
            String recordType, Long recordId);
}
