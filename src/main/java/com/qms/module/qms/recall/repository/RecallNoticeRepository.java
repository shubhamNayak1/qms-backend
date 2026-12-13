package com.qms.module.qms.recall.repository;

import com.qms.module.qms.recall.entity.RecallNotice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RecallNoticeRepository extends JpaRepository<RecallNotice, Long> {
    List<RecallNotice> findAllByRecallIdAndIsDeletedFalseOrderBySentAtDesc(Long recallId);
}
