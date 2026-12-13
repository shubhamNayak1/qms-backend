package com.qms.module.notification.repository;

import com.qms.module.notification.entity.InAppNotification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InAppNotificationRepository extends JpaRepository<InAppNotification, Long> {

    Optional<InAppNotification> findByIdAndIsDeletedFalse(Long id);

    Page<InAppNotification>     findAllByRecipientUserIdAndIsDeletedFalseOrderByCreatedAtDesc(
            Long recipientUserId, Pageable pageable);

    List<InAppNotification>     findTop50ByRecipientUserIdAndReadAtIsNullAndIsDeletedFalseOrderByCreatedAtDesc(
            Long recipientUserId);

    long countByRecipientUserIdAndReadAtIsNullAndIsDeletedFalse(Long recipientUserId);
}
