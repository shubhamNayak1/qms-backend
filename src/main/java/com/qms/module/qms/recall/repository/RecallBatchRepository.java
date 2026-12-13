package com.qms.module.qms.recall.repository;

import com.qms.module.qms.recall.entity.RecallBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RecallBatchRepository extends JpaRepository<RecallBatch, Long> {
    List<RecallBatch> findAllByRecallIdAndIsDeletedFalseOrderByBatchNumberAsc(Long recallId);
}
