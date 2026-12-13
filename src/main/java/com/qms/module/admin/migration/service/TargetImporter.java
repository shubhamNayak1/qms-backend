package com.qms.module.admin.migration.service;

import com.qms.module.admin.migration.entity.MigrationJob;

import java.util.Map;

/**
 * Phase 3 Block #10 — one row → one target record. Implementations are
 * Spring beans picked up automatically by MigrationService by
 * {@link #handles(MigrationJob.TargetKind)}. Keep implementations
 * side-effect-free aside from inserting the target record — logging
 * and counters belong in the orchestrator.
 */
public interface TargetImporter {
    boolean handles(MigrationJob.TargetKind kind);
    ImportResult importOne(MigrationJob job, Map<String, String> source) throws Exception;

    record ImportResult(Long targetId, String targetNumber) {}
}
