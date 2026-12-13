package com.qms.module.notification.repository;

import com.qms.module.notification.entity.EmailTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EmailTemplateRepository extends JpaRepository<EmailTemplate, Long> {
    Optional<EmailTemplate> findByCodeAndIsDeletedFalse(String code);
    List<EmailTemplate> findAllByIsDeletedFalseOrderByCodeAsc();
}
