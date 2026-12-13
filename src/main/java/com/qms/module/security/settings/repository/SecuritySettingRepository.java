package com.qms.module.security.settings.repository;

import com.qms.module.security.settings.entity.SecuritySetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SecuritySettingRepository extends JpaRepository<SecuritySetting, Long> {
    List<SecuritySetting> findAllByIsDeletedFalseOrderBySettingKeyAsc();
    Optional<SecuritySetting> findBySettingKeyAndIsDeletedFalse(String settingKey);
}
