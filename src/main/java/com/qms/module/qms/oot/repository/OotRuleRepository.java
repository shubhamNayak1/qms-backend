package com.qms.module.qms.oot.repository;

import com.qms.module.qms.oot.entity.OotRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OotRuleRepository extends JpaRepository<OotRule, Long> {
    List<OotRule> findAllByIsDeletedFalseOrderByProductNameAscTestNameAsc();
    Optional<OotRule> findByProductNameAndTestNameAndIsDeletedFalse(String product, String test);
}
