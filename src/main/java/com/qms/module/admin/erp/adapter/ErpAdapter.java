package com.qms.module.admin.erp.adapter;

import com.qms.module.admin.erp.entity.ErpConnector;

import java.util.Optional;

/**
 * Phase 4 Stage 9H — ERP adapter SPI.
 *
 * One implementation per vendor family. Adapters consume an
 * {@link ErpConnector} row at call time, so the same adapter
 * serves multiple tenants (dev / staging / prod) with different
 * baseUrl + credentialRef values.
 *
 * Adapters MUST read the secret value at call time via the env
 * resolver, NEVER keep it in a field or log it. The connector row
 * carries only the ref.
 *
 * Methods return Optional so a 404 / blank response does not force
 * callers into try-catch pyramids. Hard errors (network, auth
 * failure, protocol error) bubble up as runtime exceptions so the
 * caller surfaces them in the admin UI.
 */
public interface ErpAdapter {

    /** Which connector kinds this adapter handles. */
    boolean supports(ErpConnector.Kind kind);

    /** Short, human-readable ping result. Never leaks the credential. */
    PingResult ping(ErpConnector connector);

    /** Fetch a material/item master by vendor-specific code. */
    Optional<MaterialRecord> fetchMaterial(ErpConnector connector, String code);

    /** Fetch a batch/lot by vendor-specific id. */
    Optional<BatchRecord> fetchBatch(ErpConnector connector, String batchId);

    // ─── Shared records ──────────────────────────────────────

    record PingResult(boolean ok, String message, int httpStatus) {}

    record MaterialRecord(String code, String name, String unit, String status) {}

    record BatchRecord(String batchId, String materialCode, String status, String expiryDate) {}
}
