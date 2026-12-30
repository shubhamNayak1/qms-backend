package com.qms.module.dms.copy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CopyRequestRepository extends JpaRepository<CopyRequest, Long> {
    List<CopyRequest> findByStatusOrderByRequestedAtAsc(CopyRequest.Status status);
    List<CopyRequest> findByRequestedByIdOrderByRequestedAtDesc(Long userId);
    boolean existsByDocumentIdAndRequestedByIdAndStatus(Long documentId, Long userId, CopyRequest.Status status);
}
