package com.qms.module.notification.repository;

import com.qms.module.notification.entity.EmailDigestQueueEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EmailDigestQueueRepository extends JpaRepository<EmailDigestQueueEntry, Long> {

    List<EmailDigestQueueEntry> findAllByUserIdAndSentAtIsNullOrderByQueuedAtAsc(Long userId);
}
