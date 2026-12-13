package com.qms.module.notification.repository;

import com.qms.module.notification.entity.UserNotifyPref;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserNotifyPrefRepository extends JpaRepository<UserNotifyPref, Long> {
    Optional<UserNotifyPref> findByUserIdAndEventCodeAndIsDeletedFalse(Long userId, String eventCode);
    List<UserNotifyPref>     findAllByUserIdAndIsDeletedFalseOrderByEventCodeAsc(Long userId);
}
