package com.qms.module.notification.repository;

import com.qms.module.notification.entity.NotificationPref;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationPrefRepository extends JpaRepository<NotificationPref, Long> {

    List<NotificationPref> findAllByScopeAndScopeIdAndIsDeletedFalse(
            NotificationPref.Scope scope, Long scopeId);

    Optional<NotificationPref> findByScopeAndScopeIdAndEventCodeAndIsDeletedFalse(
            NotificationPref.Scope scope, Long scopeId, String eventCode);
}
