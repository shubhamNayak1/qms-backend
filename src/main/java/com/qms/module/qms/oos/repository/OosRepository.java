package com.qms.module.qms.oos.repository;

import com.qms.module.qms.oos.entity.Oos;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OosRepository extends JpaRepository<Oos, Long>, JpaSpecificationExecutor<Oos> {
    Optional<Oos> findByIdAndIsDeletedFalse(Long id);
    Optional<Oos> findByRecordNumberAndIsDeletedFalse(String recordNumber);
    long countByRecordNumberStartingWith(String prefix);
}
