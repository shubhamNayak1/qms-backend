package com.qms.module.dashboard.repository;

import com.qms.module.dashboard.entity.DashboardTileVisibility;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DashboardTileVisibilityRepository
        extends JpaRepository<DashboardTileVisibility, String> {
}
