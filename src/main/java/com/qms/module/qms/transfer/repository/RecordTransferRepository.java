package com.qms.module.qms.transfer.repository;

import com.qms.module.qms.transfer.entity.RecordTransfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RecordTransferRepository extends JpaRepository<RecordTransfer, Long> {
    List<RecordTransfer> findTop100ByIsDeletedFalseOrderByExecutedAtDesc();
    List<RecordTransfer> findAllByFromUserIdAndIsDeletedFalseOrderByExecutedAtDesc(Long fromUserId);
}
