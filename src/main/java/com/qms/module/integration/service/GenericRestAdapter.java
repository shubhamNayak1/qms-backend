package com.qms.module.integration.service;

import com.qms.module.integration.entity.IntegrationConnector;
import com.qms.module.integration.entity.IntegrationMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Objects;

/**
 * Phase 3 Block #15 — generic REST adapter.
 *
 * Handles GENERIC_REST connectors; a good number of LIMS and MES
 * systems expose plain JSON over HTTPS so this covers the common
 * case. SAP/Oracle specific adapters come next as dedicated Spring
 * beans.
 *
 * Auth schemes supported:
 *   NONE / BASIC / BEARER
 * OAUTH2_CC and HMAC still need per-site wiring; adapter throws so
 * the hub records the failure and retries don't thrash.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GenericRestAdapter implements ConnectorAdapter {

    private final RestClient.Builder clientBuilder;

    @Override public boolean handles(IntegrationConnector.Kind kind) {
        return kind == IntegrationConnector.Kind.GENERIC_REST
            || kind == IntegrationConnector.Kind.LIMS
            || kind == IntegrationConnector.Kind.MES;
    }

    @Override public DispatchResult send(IntegrationConnector c, IntegrationMessage msg) {
        String url = Objects.requireNonNullElse(c.getBaseUrl(), "") + "/" + msg.getTopic();
        RestClient client = clientBuilder.baseUrl(url).build();
        var spec = client.post().uri("").contentType(MediaType.APPLICATION_JSON);
        switch (c.getAuthScheme()) {
            case BASIC  -> spec = spec.header(HttpHeaders.AUTHORIZATION, "Basic " + c.getAuthSecretRef());
            case BEARER -> spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + c.getAuthSecretRef());
            case NONE   -> { /* no-op */ }
            default     -> throw new IllegalStateException("Auth scheme not wired: " + c.getAuthScheme());
        }
        ResponseEntity<String> resp = spec.body(msg.getPayloadJson() == null ? "{}" : msg.getPayloadJson())
                .retrieve()
                .toEntity(String.class);
        return new DispatchResult(resp.getStatusCode().value(), resp.getBody());
    }
}
