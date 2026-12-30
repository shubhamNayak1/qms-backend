package com.qms.module.dms.repository;

import com.qms.module.dms.entity.DocumentReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DocumentReviewRepository extends JpaRepository<DocumentReview, Long> {
    List<DocumentReview> findByDocumentIdOrderByReviewedAtDesc(Long documentId);
}
