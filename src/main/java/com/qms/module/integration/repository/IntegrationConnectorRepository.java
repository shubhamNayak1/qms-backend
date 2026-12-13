package com.qms.module.integration.repository;

import com.qms.module.integration.entity.IntegrationConnector;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface IntegrationConnectorRepository extends JpaRepository<IntegrationConnector, Long> {
    List<IntegrationConnector> findAllByIsDeletedFalseOrderByNameAsc();
    Optional<IntegrationConnector> findByIdAndIsDeletedFalse(Long id);
    Optional<IntegrationConnector> findByCodeAndIsDeletedFalse(String code);
}
