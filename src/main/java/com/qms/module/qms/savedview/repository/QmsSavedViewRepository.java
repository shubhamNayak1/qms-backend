package com.qms.module.qms.savedview.repository;

import com.qms.module.qms.savedview.entity.QmsSavedView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface QmsSavedViewRepository extends JpaRepository<QmsSavedView, Long> {

    Optional<QmsSavedView> findByIdAndIsDeletedFalse(Long id);

    /**
     * Views visible to the given caller for a module — their own PRIVATE
     * ones, any DEPT view scoped to their dept, and every GLOBAL view.
     * Ordered most-recent-first; the UI pins defaults to the head.
     */
    @Query("""
            SELECT v FROM QmsSavedView v
            WHERE v.moduleKey = :module
              AND ((v.isDeleted = false
                    AND (v.scope = 'GLOBAL'
                         OR (v.scope = 'PRIVATE' AND v.ownerUserId = :userId)
                         OR (v.scope = 'DEPT' AND v.deptId = :deptId)))
                   OR (v.isDeleted = true AND v.ownerUserId = :userId))
            ORDER BY v.isDefault DESC, v.updatedAt DESC
            """)
    List<QmsSavedView> findVisible(@Param("module") String module,
                                    @Param("userId") Long userId,
                                    @Param("deptId") Long deptId);

    Optional<QmsSavedView> findByOwnerUserIdAndModuleKeyAndIsDefaultTrueAndIsDeletedFalse(
            Long ownerUserId, String moduleKey);
}
