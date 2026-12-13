package com.qms.module.qms.supplier.repository;

import com.qms.module.qms.supplier.entity.Supplier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SupplierRepository extends JpaRepository<Supplier, Long> {
    List<Supplier> findAllByIsDeletedFalseOrderByLegalNameAsc();
    Optional<Supplier> findByIdAndIsDeletedFalse(Long id);
    Optional<Supplier> findBySupplierCodeAndIsDeletedFalse(String code);
}
