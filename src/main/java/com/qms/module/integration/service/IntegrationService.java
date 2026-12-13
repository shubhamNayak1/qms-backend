package com.qms.module.integration.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.integration.entity.IntegrationConnector;
import com.qms.module.integration.entity.IntegrationMessage;
import com.qms.module.integration.repository.IntegrationConnectorRepository;
import com.qms.module.integration.repository.IntegrationMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 3 Block #15 — integration hub.
 *
 * Connectors describe an external system (SAP / Oracle / LIMS / MES /
 * generic REST / SOAP) and how we authenticate to it. auth_secret_ref
 * is an opaque pointer to a vault / env entry — secrets never land
 * in the database.
 *
 * Messages are the audit ledger. Every inbound ingest and every
 * outbound dispatch creates a message row; the retry runner picks
 * up PENDING / RETRYING rows whose next_attempt_at ≤ now and hands
 * them to the matching ConnectorAdapter. Exponential backoff on
 * failure, DEAD after 7 attempts.
 *
 * ConnectorAdapter is a Spring strategy keyed by Kind — this service
 * does the ledger + retry loop, adapters do the wire format.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationService {

    private static final int MAX_ATTEMPTS = 7;

    private final IntegrationConnectorRepository connectorRepo;
    private final IntegrationMessageRepository   messageRepo;
    private final List<ConnectorAdapter>         adapters;

    // ── Connector CRUD ──

    @Transactional(readOnly = true)
    public List<IntegrationConnector> list() {
        return connectorRepo.findAllByIsDeletedFalseOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public IntegrationConnector get(Long id) {
        return connectorRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("IntegrationConnector", id));
    }

    @Transactional
    public IntegrationConnector save(IntegrationConnector req) {
        IntegrationConnector row = req.getId() == null ? new IntegrationConnector() : get(req.getId());
        if (row.getId() == null) {
            if (req.getCode() == null || req.getKind() == null || req.getName() == null) {
                throw AppException.badRequest("code, kind, name are required.");
            }
            if (connectorRepo.findByCodeAndIsDeletedFalse(req.getCode()).isPresent()) {
                throw AppException.badRequest("Connector code already exists: " + req.getCode());
            }
            row.setCode(req.getCode());
        }
        row.setName(req.getName());
        row.setKind(req.getKind());
        row.setDirection(req.getDirection() == null ? IntegrationConnector.Direction.BOTH : req.getDirection());
        row.setBaseUrl(req.getBaseUrl());
        row.setAuthScheme(req.getAuthScheme() == null ? IntegrationConnector.AuthScheme.NONE : req.getAuthScheme());
        row.setAuthSecretRef(req.getAuthSecretRef());
        row.setConfigJson(req.getConfigJson());
        row.setEnabled(req.isEnabled());
        return connectorRepo.save(row);
    }

    // ── Message queue ──

    @Transactional(readOnly = true)
    public List<IntegrationMessage> messages(Long connectorId) {
        return messageRepo.findAllByConnectorIdAndIsDeletedFalseOrderByIdDesc(connectorId);
    }

    @Transactional
    public IntegrationMessage enqueueOutbound(Long connectorId, String topic, String payloadJson, String externalRef) {
        IntegrationConnector c = get(connectorId);
        if (!c.isEnabled()) throw AppException.badRequest("Connector is disabled: " + c.getCode());
        IntegrationMessage msg = IntegrationMessage.builder()
                .connectorId(connectorId)
                .direction(IntegrationMessage.Direction.OUTBOUND)
                .topic(topic)
                .status(IntegrationMessage.Status.PENDING)
                .payloadJson(payloadJson)
                .externalRef(externalRef)
                .nextAttemptAt(ZoneIds.nowApp())
                .build();
        return messageRepo.save(msg);
    }

    @Transactional
    public IntegrationMessage recordInbound(Long connectorId, String topic, String payloadJson, String externalRef) {
        get(connectorId);
        IntegrationMessage msg = IntegrationMessage.builder()
                .connectorId(connectorId)
                .direction(IntegrationMessage.Direction.INBOUND)
                .topic(topic)
                .status(IntegrationMessage.Status.ACKED)
                .payloadJson(payloadJson)
                .externalRef(externalRef)
                .build();
        return messageRepo.save(msg);
    }

    // ── Retry runner ──

    @Scheduled(cron = "*/30 * * * * *", zone = "${app.timezone:Asia/Kolkata}")
    @Transactional
    public void drainQueue() {
        LocalDateTime now = ZoneIds.nowApp();
        List<IntegrationMessage> due = messageRepo
                .findTop100ByStatusInAndNextAttemptAtLessThanEqualAndIsDeletedFalseOrderByNextAttemptAtAsc(
                        List.of(IntegrationMessage.Status.PENDING, IntegrationMessage.Status.RETRYING), now);
        for (IntegrationMessage msg : due) dispatch(msg, now);
    }

    protected void dispatch(IntegrationMessage msg, LocalDateTime now) {
        IntegrationConnector c;
        try { c = get(msg.getConnectorId()); }
        catch (Exception e) { markFailed(msg, "Connector missing: " + e.getMessage(), now); return; }
        if (!c.isEnabled()) { markFailed(msg, "Connector disabled", now); return; }

        ConnectorAdapter adapter = adapters.stream()
                .filter(a -> a.handles(c.getKind()))
                .findFirst()
                .orElse(null);
        if (adapter == null) { markFailed(msg, "No adapter for " + c.getKind(), now); return; }

        try {
            ConnectorAdapter.DispatchResult r = adapter.send(c, msg);
            msg.setStatus(IntegrationMessage.Status.ACKED);
            msg.setResponseJson(r.responseJson());
            msg.setHttpStatus(r.httpStatus());
            msg.setErrorMessage(null);
            messageRepo.save(msg);
            c.setLastOkAt(now);
            c.setLastError(null);
            connectorRepo.save(c);
        } catch (Exception e) {
            markFailed(msg, e.getMessage(), now);
            c.setLastFailAt(now);
            c.setLastError(e.getMessage());
            connectorRepo.save(c);
        }
    }

    private void markFailed(IntegrationMessage msg, String err, LocalDateTime now) {
        int attempts = msg.getAttempts() + 1;
        msg.setAttempts(attempts);
        msg.setErrorMessage(err);
        if (attempts >= MAX_ATTEMPTS) {
            msg.setStatus(IntegrationMessage.Status.DEAD);
            msg.setNextAttemptAt(null);
        } else {
            msg.setStatus(IntegrationMessage.Status.RETRYING);
            // Exponential backoff: 30s, 1m, 2m, 4m, 8m, 16m, 32m
            long delaySec = 30L * (1L << (attempts - 1));
            msg.setNextAttemptAt(now.plus(Duration.ofSeconds(delaySec)));
        }
        messageRepo.save(msg);
    }
}
