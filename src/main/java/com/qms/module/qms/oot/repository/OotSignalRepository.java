package com.qms.module.qms.oot.repository;

import com.qms.module.qms.oot.entity.OotSignal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OotSignalRepository extends JpaRepository<OotSignal, Long> {

    List<OotSignal> findAllByIsDeletedFalseOrderByObservedAtDesc();

    List<OotSignal> findAllByRuleIdAndIsDeletedFalseOrderByObservedAtDesc(Long ruleId);

    List<OotSignal> findAllByAcknowledgedAtIsNullAndIsDeletedFalseOrderByObservedAtDesc();
}
