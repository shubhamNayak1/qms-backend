package com.qms.module.admin.erp.adapter;

import com.qms.module.admin.erp.entity.ErpConnector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Phase 4 Stage 9H — HTTP adapter base. Handles credential lookup,
 * header assembly and a shared ping path so each vendor adapter
 * only overrides what differs.
 *
 * Credential lookup order for {@code credentialRef "SAP_TOKEN"}:
 *   1. Environment variable {@code SAP_TOKEN}
 *   2. Spring property {@code SAP_TOKEN} (so a Render env-var and a
 *      Spring @Value-style property both work without special-casing).
 * A null / blank credential ref means the connector is unauthenticated
 * — valid for internal networks behind a service mesh.
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractHttpErpAdapter implements ErpAdapter {

    protected final Environment env;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    @Override
    public PingResult ping(ErpConnector connector) {
        String url = trimRight(connector.getBaseUrl(), '/') + pingPath();
        try {
            HttpResponse<String> resp = send(connector, HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET());
            boolean ok = resp.statusCode() >= 200 && resp.statusCode() < 300;
            return new PingResult(ok,
                    ok ? "OK" : "HTTP " + resp.statusCode(),
                    resp.statusCode());
        } catch (Exception ex) {
            return new PingResult(false, "unreachable: " + ex.getClass().getSimpleName()
                    + " — " + ex.getMessage(), 0);
        }
    }

    protected HttpResponse<String> send(ErpConnector c, HttpRequest.Builder b) throws Exception {
        for (Map.Entry<String, String> h : authHeaders(c).entrySet()) {
            b.header(h.getKey(), h.getValue());
        }
        b.header("Accept", "application/json");
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected Map<String, String> authHeaders(ErpConnector c) {
        String ref = c.getCredentialRef();
        if (ref == null || ref.isBlank()
                || c.getAuthMethod() == null
                || c.getAuthMethod() == ErpConnector.AuthMethod.NONE) {
            return Map.of();
        }
        String secret = env.getProperty(ref);
        if (secret == null || secret.isBlank()) {
            // Fail softly: the connector row is valid but the
            // operator forgot to add the env var. A 401 upstream
            // is more informative than silently no-op.
            log.warn("ERP connector {} references env '{}' but it is not set", c.getCode(), ref);
            return Map.of();
        }
        return switch (c.getAuthMethod()) {
            case BEARER   -> Map.of("Authorization", "Bearer " + secret);
            case API_KEY  -> Map.of("X-API-Key", secret);
            case BASIC    -> Map.of("Authorization", "Basic " +
                    Base64.getEncoder().encodeToString(secret.getBytes()));
            case OAUTH2_CC -> Map.of("Authorization", "Bearer " + secret); // caller mints & stashes
            default        -> Map.of();
        };
    }

    /** Vendor adapters override to the ping path they expose. */
    protected abstract String pingPath();

    protected static String trimRight(String s, char c) {
        int n = s.length();
        while (n > 0 && s.charAt(n - 1) == c) n--;
        return s.substring(0, n);
    }
}
