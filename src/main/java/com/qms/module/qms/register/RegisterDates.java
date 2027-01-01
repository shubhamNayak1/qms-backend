package com.qms.module.qms.register;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/** Dates in the quality registers somebody has to keep: calibration, maintenance, qualification, reviews, measures and OOS. */
@Component
@RequiredArgsConstructor
public class RegisterDates {

    private static final String OPEN = """
            SELECT 'EQUIPMENT' AS reg, 'Calibration' AS what, equipment_tag AS number, name, next_calibration_on AS due, NULL AS owner
              FROM qms_equipment WHERE NOT is_deleted AND status <> 'RETIRED'
            UNION ALL SELECT 'EQUIPMENT', 'Maintenance', equipment_tag, name, next_pm_on, NULL
              FROM qms_equipment WHERE NOT is_deleted AND status <> 'RETIRED'
            UNION ALL SELECT 'SUPPLIER', 'Supplier qualification', supplier_code, legal_name, next_requal_date, NULL
              FROM qms_supplier WHERE NOT is_deleted AND status <> 'DISQUALIFIED'
            UNION ALL SELECT 'RISK', 'Risk review', risk_number, title, next_review_date, owner_name
              FROM qms_risk WHERE NOT is_deleted AND status <> 'CLOSED'
            UNION ALL SELECT 'RISK', 'Risk measure', r.risk_number, c.description, c.due_date, COALESCE(c.owner_name, r.owner_name)
              FROM qms_risk_control c JOIN qms_risk r ON r.id = c.risk_id
             WHERE NOT c.is_deleted AND NOT r.is_deleted AND c.completed_at IS NULL AND r.status <> 'CLOSED'
            UNION ALL SELECT 'OOS', 'OOS investigation', record_number, title, due_date, NULL
              FROM qms_oos WHERE NOT is_deleted AND status NOT IN ('CLOSED', 'REJECTED', 'CANCELLED')
            """;

    private final JdbcTemplate   jdbc;
    private final RegisterAccess access;

    /** @param owner the name of whoever takes care, or null: then everyone who keeps the register */
    public record Due(Register register, String what, String number, String name, LocalDate due, String owner) {}

    public List<Due> until(LocalDate last) {
        return jdbc.query("SELECT * FROM (" + OPEN + ") d WHERE due <= ? ORDER BY due, number",
                (rs, n) -> new Due(Register.valueOf(rs.getString("reg")), rs.getString("what"), rs.getString("number"), rs.getString("name"),
                        rs.getDate("due").toLocalDate(), rs.getString("owner")), last);
    }

    /** Is it for the signed-in person? */
    public boolean isMine(Due d) {
        return access.may(d.register().getFilePermission()) || d.owner() != null && d.owner().trim().equalsIgnoreCase(access.me().getFullName());
    }
}
