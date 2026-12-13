package com.qms.module.admin.featureflag.repository;

import com.qms.module.admin.featureflag.entity.FeatureFlag;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FeatureFlagRepository extends JpaRepository<FeatureFlag, Long> {
    List<FeatureFlag> findAllByIsDeletedFalseOrderByFlagKeyAsc();
    Optional<FeatureFlag> findByFlagKeyAndIsDeletedFalse(String flagKey);
    Optional<FeatureFlag> findByIdAndIsDeletedFalse(Long id);
}
