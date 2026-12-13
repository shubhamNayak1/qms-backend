package com.qms.module.admin.erp.adapter;

import com.qms.module.admin.erp.entity.ErpConnector;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/**
 * Phase 4 Stage 9H — Oracle Fusion ERP Cloud adapter.
 *
 * Hits the standard Fusion REST endpoints
 * {@code /fscmRestApi/resources/11.13.18.05/itemsV2} and
 * {@code /fscmRestApi/resources/11.13.18.05/batchLots} unless
 * overridden via the connector's optionsJson. Minimal response
 * parsing identical in spirit to the SAP adapter — just enough to
 * populate our records.
 */
@Component
public class OracleErpAdapter extends AbstractHttpErpAdapter {

    public OracleErpAdapter(Environment env) { super(env); }

    @Override
    public boolean supports(ErpConnector.Kind kind) { return kind == ErpConnector.Kind.ORACLE; }

    @Override
    protected String pingPath() { return "/fscmRestApi/resources/11.13.18.05/items?limit=1"; }

    @Override
    public Optional<MaterialRecord> fetchMaterial(ErpConnector c, String code) {
        String url = trimRight(c.getBaseUrl(), '/')
                + "/fscmRestApi/resources/11.13.18.05/items?q=ItemNumber=" + code;
        try {
            HttpResponse<String> r = send(c, HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15)).GET());
            if (r.statusCode() >= 300) {
                throw new RuntimeException("Oracle returned HTTP " + r.statusCode());
            }
            String body = r.body();
            if (body == null || body.isBlank() || !body.contains("\"items\"")) return Optional.empty();
            return Optional.of(new MaterialRecord(
                    extract(body, "ItemNumber"),
                    extract(body, "ItemDescription"),
                    extract(body, "PrimaryUOMValue"),
                    extract(body, "LifecyclePhaseValue")));
        } catch (Exception ex) {
            throw new RuntimeException("Oracle fetchMaterial failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Optional<BatchRecord> fetchBatch(ErpConnector c, String batchId) {
        String url = trimRight(c.getBaseUrl(), '/')
                + "/fscmRestApi/resources/11.13.18.05/inventoryItemLots?q=LotNumber=" + batchId;
        try {
            HttpResponse<String> r = send(c, HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15)).GET());
            if (r.statusCode() >= 300) {
                throw new RuntimeException("Oracle returned HTTP " + r.statusCode());
            }
            String body = r.body();
            if (body == null || body.isBlank() || !body.contains("\"items\"")) return Optional.empty();
            return Optional.of(new BatchRecord(
                    extract(body, "LotNumber"),
                    extract(body, "ItemNumber"),
                    extract(body, "LotStatusCode"),
                    extract(body, "LotExpirationDate")));
        } catch (Exception ex) {
            throw new RuntimeException("Oracle fetchBatch failed: " + ex.getMessage(), ex);
        }
    }

    private static String extract(String json, String key) {
        if (json == null) return null;
        int i = json.indexOf("\"" + key + "\"");
        if (i < 0) return null;
        int c = json.indexOf(':', i);
        if (c < 0) return null;
        int start = c + 1;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        if (start >= json.length()) return null;
        if (json.charAt(start) == '"') {
            int end = json.indexOf('"', start + 1);
            return end < 0 ? null : json.substring(start + 1, end);
        }
        int end = start;
        while (end < json.length() && ",}\n\r".indexOf(json.charAt(end)) < 0) end++;
        return json.substring(start, end).trim();
    }
}
