package com.qms.module.admin.erp.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.erp.adapter.ErpAdapter;
import com.qms.module.admin.erp.entity.ErpConnector;
import com.qms.module.admin.erp.repository.ErpConnectorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Phase 4 Stage 9H — ERP connector service.
 *
 * Owns the connector rows and routes runtime calls to the right
 * {@link ErpAdapter} via supports(kind). Ping results are persisted
 * on the row so the admin tab shows "last seen" without hitting the
 * ERP on every page load.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ErpConnectorService {

    private final ErpConnectorRepository repo;
    private final List<ErpAdapter>       adapters;

    @Transactional(readOnly = true)
    public List<ErpConnector> listAll() {
        return repo.findAllByIsDeletedFalseOrderByKindAscCodeAsc();
    }

    @Transactional(readOnly = true)
    public ErpConnector get(Long id) {
        return repo.findById(id)
                .filter(c -> !Boolean.TRUE.equals(c.getIsDeleted()))
                .orElseThrow(() -> AppException.notFound("ErpConnector", id));
    }

    @Transactional
    public ErpConnector save(ErpConnector req) {
        if (req.getCode() == null || req.getCode().isBlank())
            throw AppException.badRequest("code is required");
        if (req.getKind() == null)
            throw AppException.badRequest("kind is required (SAP | ORACLE | OTHER)");
        if (req.getBaseUrl() == null || req.getBaseUrl().isBlank())
            throw AppException.badRequest("baseUrl is required");

        String key = req.getCode().trim().toUpperCase();
        ErpConnector row = repo.findByCodeAndIsDeletedFalse(key).orElseGet(ErpConnector::new);
        row.setCode(key);
        row.setName(req.getName() == null ? key : req.getName().trim());
        row.setKind(req.getKind());
        row.setBaseUrl(req.getBaseUrl().trim());
        row.setAuthMethod(req.getAuthMethod() == null
                ? ErpConnector.AuthMethod.BEARER : req.getAuthMethod());
        row.setCredentialRef(trimOrNull(req.getCredentialRef()));
        row.setTenant(trimOrNull(req.getTenant()));
        row.setOptionsJson(req.getOptionsJson());
        row.setEnabled(Boolean.TRUE.equals(req.getEnabled()));
        return repo.save(row);
    }

    @Transactional
    public void softDelete(Long id) {
        ErpConnector row = get(id);
        row.setIsDeleted(true);
        repo.save(row);
    }

    @Transactional
    public ErpConnector ping(Long id) {
        ErpConnector c = get(id);
        ErpAdapter a = adapterFor(c);
        var result = a.ping(c);
        c.setLastPingAt(ZoneIds.nowApp());
        c.setLastPingOk(result.ok());
        c.setLastPingMessage(trimTo(result.message(), 400));
        return repo.save(c);
    }

    @Transactional(readOnly = true)
    public Optional<ErpAdapter.MaterialRecord> fetchMaterial(Long id, String code) {
        ErpConnector c = get(id);
        if (!Boolean.TRUE.equals(c.getEnabled()))
            throw AppException.badRequest("Connector is disabled.");
        return adapterFor(c).fetchMaterial(c, code);
    }

    @Transactional(readOnly = true)
    public Optional<ErpAdapter.BatchRecord> fetchBatch(Long id, String batchId) {
        ErpConnector c = get(id);
        if (!Boolean.TRUE.equals(c.getEnabled()))
            throw AppException.badRequest("Connector is disabled.");
        return adapterFor(c).fetchBatch(c, batchId);
    }

    // ── internals ──
    private ErpAdapter adapterFor(ErpConnector c) {
        return adapters.stream()
                .filter(a -> a.supports(c.getKind()))
                .findFirst()
                .orElseThrow(() -> AppException.internalError(
                        "No ErpAdapter registered for kind " + c.getKind()));
    }

    private static String trimOrNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
    private static String trimTo(String s, int n) {
        if (s == null) return null;
        return s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }
}
