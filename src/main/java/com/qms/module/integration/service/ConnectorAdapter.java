package com.qms.module.integration.service;

import com.qms.module.integration.entity.IntegrationConnector;
import com.qms.module.integration.entity.IntegrationMessage;

/**
 * Phase 3 Block #15 — one external system adapter. Implementations
 * register with the hub as Spring beans, matched to a connector kind
 * by {@link #handles(IntegrationConnector.Kind)}. Keep adapters pure
 * wire-format translators; the hub owns the ledger and retry loop.
 */
public interface ConnectorAdapter {
    boolean handles(IntegrationConnector.Kind kind);
    DispatchResult send(IntegrationConnector connector, IntegrationMessage msg) throws Exception;

    record DispatchResult(Integer httpStatus, String responseJson) {}
}
