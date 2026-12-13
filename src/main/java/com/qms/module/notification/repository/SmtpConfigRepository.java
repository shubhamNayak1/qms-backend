package com.qms.module.notification.repository;

import com.qms.module.notification.entity.SmtpConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SmtpConfigRepository extends JpaRepository<SmtpConfig, Long> {
}
