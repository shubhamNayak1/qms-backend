package com.qms.module.admin.featureflag.repository;

import com.qms.module.admin.featureflag.entity.FeatureFlagChange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FeatureFlagChangeRepository extends JpaRepository<FeatureFlagChange, Long> {
    List<FeatureFlagChange> findAllByFlagIdAndIsDeletedFalseOrderByChangedAtDesc(Long flagId);
}
