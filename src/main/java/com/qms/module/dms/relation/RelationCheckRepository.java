package com.qms.module.dms.relation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RelationCheckRepository extends JpaRepository<RelationCheck, Long> {
    List<RelationCheck> findByCheckedAtIsNull();
    List<RelationCheck> findByDocNumberOrderByIdDesc(String docNumber);
    Optional<RelationCheck> findFirstByRelationIdAndCheckedAtIsNull(Long relationId);
}
