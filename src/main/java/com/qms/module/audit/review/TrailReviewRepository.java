package com.qms.module.audit.review;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TrailReviewRepository extends JpaRepository<TrailReview, Long> {
    List<TrailReview> findTop500ByOrderByIdDesc();
}
