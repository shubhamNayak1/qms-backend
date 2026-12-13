package com.qms.module.qms.recall.repository;

import com.qms.module.qms.recall.entity.Recall;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RecallRepository extends JpaRepository<Recall, Long> {
    List<Recall> findAllByIsDeletedFalseOrderByInitiatedAtDesc();
    List<Recall> findAllByIsDeletedFalseOrderByIdDesc();
    Optional<Recall> findByIdAndIsDeletedFalse(Long id);
    long countByRecallNumberStartingWith(String prefix);
}
