package com.qms.module.security.dsar.repository;

import com.qms.module.security.dsar.entity.DsarRequest;
import com.qms.module.security.dsar.entity.DsarRequest.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DsarRequestRepository extends JpaRepository<DsarRequest, Long> {
    Optional<DsarRequest> findByIdAndIsDeletedFalse(Long id);
    List<DsarRequest>     findAllByIsDeletedFalseOrderByCreatedAtDesc();
    List<DsarRequest>     findAllByStatusAndIsDeletedFalseOrderByCreatedAtDesc(Status status);
    List<DsarRequest>     findAllBySubjectUserIdAndIsDeletedFalseOrderByCreatedAtDesc(Long subjectUserId);
}
