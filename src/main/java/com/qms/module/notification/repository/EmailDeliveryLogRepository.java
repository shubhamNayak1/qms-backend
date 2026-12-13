package com.qms.module.notification.repository;

import com.qms.module.notification.entity.EmailDeliveryLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EmailDeliveryLogRepository extends JpaRepository<EmailDeliveryLog, Long> {
    List<EmailDeliveryLog> findTop200ByOrderByDispatchedAtDesc();
    List<EmailDeliveryLog> findAllByRecipientUserIdOrderByDispatchedAtDesc(Long userId);
    List<EmailDeliveryLog> findAllByTemplateCodeOrderByDispatchedAtDesc(String templateCode);
}
