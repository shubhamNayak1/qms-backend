package com.qms.module.dms.reading;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ReadingRuleRepository extends JpaRepository<ReadingRule, Long> {
    List<ReadingRule> findByDocNumberAndEndedAtIsNullOrderByIdAsc(String docNumber);

    @Query("SELECT DISTINCT r.docNumber FROM ReadingRule r WHERE r.endedAt IS NULL")
    List<String> findNumbersWithRules();
}
