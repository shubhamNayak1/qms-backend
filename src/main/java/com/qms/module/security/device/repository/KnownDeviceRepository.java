package com.qms.module.security.device.repository;

import com.qms.module.security.device.entity.KnownDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface KnownDeviceRepository extends JpaRepository<KnownDevice, Long> {
    Optional<KnownDevice> findByUserIdAndDeviceFingerprintAndIsDeletedFalse(Long userId, String fingerprint);
    List<KnownDevice> findAllByUserIdAndIsDeletedFalseOrderByLastSeenAtDesc(Long userId);
}
