package com.qms.module.qms.supplier.repository;

import com.qms.module.qms.supplier.entity.SupplierQualification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SupplierQualificationRepository extends JpaRepository<SupplierQualification, Long> {
    List<SupplierQualification> findAllBySupplierIdAndIsDeletedFalseOrderByAssessedAtDesc(Long supplierId);
}
