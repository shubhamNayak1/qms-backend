package com.qms.module.dms.relation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface DocumentRelationRepository extends JpaRepository<DocumentRelation, Long> {
    @Query("SELECT r FROM DocumentRelation r WHERE r.endedAt IS NULL AND (r.docNumber = :number OR r.otherNumber = :number) ORDER BY r.kind, r.id")
    List<DocumentRelation> findActiveOf(String number);
}
