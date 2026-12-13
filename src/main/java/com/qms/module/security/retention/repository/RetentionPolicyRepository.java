package com.qms.module.security.retention.repository;

import com.qms.module.security.retention.entity.RetentionPolicy;
import com.qms.module.security.retention.entity.RetentionPolicy.Action;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RetentionPolicyRepository extends JpaRepository<RetentionPolicy, Long> {
    Optional<RetentionPolicy> findByIdAndIsDeletedFalse(Long id);
    Optional<RetentionPolicy> findByRecordTypeAndIsDeletedFalse(String recordType);
    List<RetentionPolicy>     findAllByIsDeletedFalseOrderByRecordTypeAsc();
    List<RetentionPolicy>     findAllByActionAndLegalHoldFalseAndIsDeletedFalse(Action action);
}
