package com.qms.module.mobile.repository;

import com.qms.module.mobile.entity.MobileDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MobileDeviceRepository extends JpaRepository<MobileDevice, Long> {
    List<MobileDevice> findAllByUserIdAndIsDeletedFalse(Long userId);
    Optional<MobileDevice> findByUserIdAndDeviceIdAndIsDeletedFalse(Long userId, String deviceId);
}
