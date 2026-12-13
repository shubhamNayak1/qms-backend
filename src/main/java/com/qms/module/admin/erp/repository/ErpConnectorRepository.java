package com.qms.module.admin.erp.repository;

import com.qms.module.admin.erp.entity.ErpConnector;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ErpConnectorRepository extends JpaRepository<ErpConnector, Long> {
    List<ErpConnector> findAllByIsDeletedFalseOrderByKindAscCodeAsc();
    Optional<ErpConnector> findByCodeAndIsDeletedFalse(String code);
}
