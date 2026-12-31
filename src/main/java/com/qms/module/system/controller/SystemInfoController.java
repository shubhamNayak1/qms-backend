package com.qms.module.system.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * Surfaces build + schema metadata for the Admin → Version tab in the UI
 * and for tester / auditor sanity checks. No secrets — just what the
 * person needs to say "yes the fix is deployed" or "the DB is on V37".
 */
@RestController
@RequestMapping("/api/v1/system")
@RequiredArgsConstructor
@Tag(name = "System", description = "Build + schema metadata")
@SecurityRequirement(name = "bearerAuth")
public class SystemInfoController {

    @Autowired(required = false)
    private JdbcTemplate jdbc;

    @Autowired
    private com.qms.common.product.Products products;

    @Value("${spring.application.name:qms-backend}")
    private String appName;

    // Populated by CI from Git (e.g. BUILD_COMMIT=$(git rev-parse HEAD)).
    // Empty-string fallback keeps local dev runs quiet.
    @Value("${build.commit:local}")
    private String buildCommit;

    @Value("${build.time:}")
    private String buildTime;

    @Value("${build.version:dev}")
    private String buildVersion;

    /** Mails go out only when a mail server is set; without one messages stay in the application. */
    @Value("${qms.email.smtp.host:}")
    private String mailHost;

    @GetMapping("/info")
    @Operation(summary = "Build + schema metadata — used by the Admin Version tab")
    public Map<String, Object> info() {
        Map<String, Object> out = new HashMap<>();
        out.put("status",        "UP");
        out.put("application",   appName);
        out.put("version",       buildVersion);
        out.put("commit",        buildCommit);
        out.put("buildTime",     buildTime == null || buildTime.isBlank() ? "—" : buildTime);
        out.put("products",      products.active());
        out.put("schemaVersion", latestSchemaVersion());
        out.put("database",      databaseLabel());
        out.put("mail",          !mailHost.isBlank());
        return out;
    }

    @GetMapping("/product")
    @Operation(summary = "What this installation is called and which products it has; readable before signing in")
    public Map<String, Object> product() {
        return Map.of("name", products.appName(), "products", products.active());
    }

    /** Latest Flyway migration applied, or "—" if we can't read the table. */
    private String latestSchemaVersion() {
        if (jdbc == null) return "—";
        try {
            return jdbc.queryForObject(
                    "SELECT version FROM flyway_schema_history "
                  + "WHERE success = true ORDER BY installed_rank DESC LIMIT 1",
                    String.class);
        } catch (Exception ignored) {
            return "—";
        }
    }

    /** Short "postgres @ hostname" label — never returns credentials. */
    private String databaseLabel() {
        if (jdbc == null) return "—";
        try {
            return jdbc.queryForObject(
                    "SELECT current_database() || ' @ ' || inet_server_addr()::text",
                    String.class);
        } catch (Exception ignored) {
            try {
                return jdbc.queryForObject("SELECT current_database()", String.class);
            } catch (Exception ignored2) {
                return "—";
            }
        }
    }
}
