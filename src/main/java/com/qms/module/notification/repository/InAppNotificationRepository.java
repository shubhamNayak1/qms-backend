package com.qms.module.notification.repository;

import com.qms.module.notification.entity.InAppNotification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface InAppNotificationRepository extends JpaRepository<InAppNotification, Long> {

    Optional<InAppNotification> findByIdAndIsDeletedFalse(Long id);

    Page<InAppNotification>     findAllByRecipientUserIdAndRecordTypeInAndIsDeletedFalseOrderByCreatedAtDesc(
            Long recipientUserId, Collection<String> recordTypes, Pageable pageable);

    List<InAppNotification>     findTop50ByRecipientUserIdAndRecordTypeInAndReadAtIsNullAndIsDeletedFalseOrderByCreatedAtDesc(
            Long recipientUserId, Collection<String> recordTypes);

    @Modifying
    @Query("""
            UPDATE InAppNotification n SET n.readAt = :now
             WHERE n.recipientUserId = :user AND n.recordType IN :types AND n.readAt IS NULL AND n.isDeleted = false""")
    int markAllRead(@Param("user") Long user, @Param("types") Collection<String> types, @Param("now") LocalDateTime now);

    long countByRecipientUserIdAndRecordTypeInAndReadAtIsNullAndIsDeletedFalse(Long recipientUserId, Collection<String> recordTypes);
}
