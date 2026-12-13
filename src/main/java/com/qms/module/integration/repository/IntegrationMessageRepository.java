package com.qms.module.integration.repository;

import com.qms.module.integration.entity.IntegrationMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface IntegrationMessageRepository extends JpaRepository<IntegrationMessage, Long> {
    List<IntegrationMessage> findAllByConnectorIdAndIsDeletedFalseOrderByIdDesc(Long connectorId);
    List<IntegrationMessage> findTop100ByStatusInAndNextAttemptAtLessThanEqualAndIsDeletedFalseOrderByNextAttemptAtAsc(
            List<IntegrationMessage.Status> statuses, LocalDateTime now);
}
