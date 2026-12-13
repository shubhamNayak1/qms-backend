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
 * Phase 4 Stage 9H — SAP S/4HANA OData adapter.
 *
 * Reads from the standard API_MATERIAL_SRV and API_BATCH_SRV
 * services unless the connector's optionsJson overrides the path.
 * Payload parsing is deliberately defensive — a real SAP response
 * carries dozens of fields; we read only what this surface needs
 * and ignore the rest so vendor OData minor versions do not break
 * the integration.
 */
@Component
public class SapErpAdapter extends AbstractHttpErpAdapter {

    public SapErpAdapter(Environment env) { super(env); }

    @Override
    public boolean supports(ErpConnector.Kind kind) { return kind == ErpConnector.Kind.SAP; }

    @Override
    protected String pingPath() { return "/sap/opu/odata/sap/API_MATERIAL_SRV/"; }

    @Override
    public Optional<MaterialRecord> fetchMaterial(ErpConnector c, String code) {
        String url = trimRight(c.getBaseUrl(), '/')
                + "/sap/opu/odata/sap/API_MATERIAL_SRV/A_Product('" + code + "')?$format=json";
        try {
            HttpResponse<String> r = send(c, HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15)).GET());
            if (r.statusCode() == 404) return Optional.empty();
            if (r.statusCode() >= 300) {
                throw new RuntimeException("SAP returned HTTP " + r.statusCode());
            }
            String body = r.body();
            return Optional.of(new MaterialRecord(
                    extract(body, "Product"),
                    extract(body, "ProductDescription"),
                    extract(body, "BaseUnit"),
                    extract(body, "ProductLifecycleStatus")));
        } catch (Exception ex) {
            throw new RuntimeException("SAP fetchMaterial failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Optional<BatchRecord> fetchBatch(ErpConnector c, String batchId) {
        String url = trimRight(c.getBaseUrl(), '/')
                + "/sap/opu/odata/sap/API_BATCH_SRV/Batch('" + batchId + "')?$format=json";
        try {
            HttpResponse<String> r = send(c, HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15)).GET());
            if (r.statusCode() == 404) return Optional.empty();
            if (r.statusCode() >= 300) {
                throw new RuntimeException("SAP returned HTTP " + r.statusCode());
            }
            String body = r.body();
            return Optional.of(new BatchRecord(
                    extract(body, "Batch"),
                    extract(body, "Material"),
                    extract(body, "BatchIsInRestrictedUseStock"),
                    extract(body, "ShelfLifeExpirationDate")));
        } catch (Exception ex) {
            throw new RuntimeException("SAP fetchBatch failed: " + ex.getMessage(), ex);
        }
    }

    /**
     * Minimal tolerant JSON scalar extraction — looks for "Key":"value"
     * or "Key":value. Avoids pulling in Jackson here so the adapter stays
     * zero-dep beyond java.net.http. A real integration can swap this
     * for Jackson once the response shape is pinned.
     */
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
