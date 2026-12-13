package com.qms.module.notification.repository;

import com.qms.module.notification.entity.EmailBranding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface EmailBrandingRepository extends JpaRepository<EmailBranding, String> {
}
