package com.qms.module.dms.copy;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DmsSettingsRepository extends JpaRepository<DmsSettings, Long> {
    default DmsSettings current() { return findById(1L).orElseGet(DmsSettings::new); }
}
