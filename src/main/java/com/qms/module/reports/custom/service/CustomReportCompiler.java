package com.qms.module.reports.custom.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.module.reports.custom.dto.SavedReportSpec;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Phase 4 Stage 11 — safe compiler + executor for a SavedReportSpec.
 *
 * Invariants (any violation → AppException.badRequest, never silent coerce):
 *   • Every referenced column is on {@link #COLUMNS}.
 *   • Every operator is on {@link #OPERATORS}.
 *   • Every user value is bound as a JDBC ? parameter.
 *   • The only literal strings in the final SQL are the column names
 *     and keywords from this class — nothing from the spec is ever
 *     concatenated into SQL.
 *   • Row cap is clamped to {@link #HARD_ROW_CAP}.
 *
 * Reads bi_qms_records (a materialised view, refreshed every 15 min
 * by {@code BiRefreshRunner}).
 */
@Component
@RequiredArgsConstructor
public class CustomReportCompiler {

    public static final int HARD_ROW_CAP = 100_000;
    public static final int DEFAULT_ROW_CAP = 5_000;

    /** Allow-listed columns on bi_qms_records → human label. */
    public static final Map<String, String> COLUMNS;
    static {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        m.put("record_type",      "Module");
        m.put("record_number",    "Record #");
        m.put("title",            "Title");
        m.put("status",           "Status");
        m.put("priority",         "Priority");
        m.put("department",       "Department");
        m.put("department_id",    "Department ID");
        m.put("assigned_to_id",   "Assignee ID");
        m.put("assigned_to_name", "Assigned to");
        m.put("raised_by_id",     "Raised-by ID");
        m.put("raised_by_name",   "Raised by");
        m.put("site_id",          "Site ID");
        m.put("created_at",       "Created");
        m.put("closed_date",      "Closed");
        m.put("days_open",        "Days open");
        COLUMNS = Collections.unmodifiableMap(m);
    }

    private static final Set<String> OPERATORS = Set.of(
            "EQ", "NEQ", "IN", "NOT_IN", "LIKE",
            "GT", "GTE", "LT", "LTE", "BETWEEN",
            "IS_NULL", "IS_NOT_NULL"
    );

    private final JdbcTemplate jdbc;
    private final ObjectMapper om;

    public SavedReportSpec parse(String json) {
        if (json == null || json.isBlank()) {
            throw AppException.badRequest("Report definition is empty.");
        }
        try {
            return om.readValue(json, SavedReportSpec.class);
        } catch (Exception ex) {
            throw AppException.badRequest("Report definition is not valid JSON: " + ex.getMessage());
        }
    }

    public String serialize(SavedReportSpec spec) {
        validate(spec);
        try {
            return om.writeValueAsString(spec);
        } catch (Exception ex) {
            throw AppException.internalError("Failed to serialize report definition.");
        }
    }

    public void validate(SavedReportSpec spec) {
        if (spec == null) throw AppException.badRequest("Report definition is required.");
        if (spec.getColumns() == null || spec.getColumns().isEmpty()) {
            throw AppException.badRequest("At least one column is required.");
        }
        for (String c : spec.getColumns()) {
            if (!COLUMNS.containsKey(c)) {
                throw AppException.badRequest("Column not allowed: " + c);
            }
        }
        if (spec.getFilters() != null) {
            for (SavedReportSpec.Filter f : spec.getFilters()) {
                if (f == null || f.getField() == null || !COLUMNS.containsKey(f.getField())) {
                    throw AppException.badRequest("Filter field not allowed: "
                            + (f == null ? "null" : f.getField()));
                }
                if (f.getOp() == null || !OPERATORS.contains(f.getOp())) {
                    throw AppException.badRequest("Operator not allowed: "
                            + (f == null ? "null" : f.getOp()));
                }
            }
        }
        if (spec.getSort() != null) {
            for (SavedReportSpec.Sort s : spec.getSort()) {
                if (s == null || s.getField() == null || !COLUMNS.containsKey(s.getField())) {
                    throw AppException.badRequest("Sort field not allowed: "
                            + (s == null ? "null" : s.getField()));
                }
            }
        }
    }

    /**
     * Compile the spec into a parameterised {@link CompiledQuery}.
     * The caller runs it via {@link #execute(CompiledQuery)}.
     */
    public CompiledQuery compile(SavedReportSpec spec) {
        validate(spec);

        StringBuilder sql = new StringBuilder("SELECT ");
        List<String> labels = new ArrayList<>(spec.getColumns().size());
        for (int i = 0; i < spec.getColumns().size(); i++) {
            if (i > 0) sql.append(", ");
            String col = spec.getColumns().get(i);  // validated against COLUMNS above
            sql.append(col);
            labels.add(COLUMNS.get(col));
        }
        sql.append(" FROM bi_qms_records");

        List<Object> params = new ArrayList<>();
        if (spec.getFilters() != null && !spec.getFilters().isEmpty()) {
            sql.append(" WHERE ");
            boolean first = true;
            for (SavedReportSpec.Filter f : spec.getFilters()) {
                if (!first) sql.append(" AND ");
                first = false;
                appendFilter(sql, params, f);
            }
        }

        if (spec.getSort() != null && !spec.getSort().isEmpty()) {
            sql.append(" ORDER BY ");
            for (int i = 0; i < spec.getSort().size(); i++) {
                SavedReportSpec.Sort s = spec.getSort().get(i);
                if (i > 0) sql.append(", ");
                sql.append(s.getField());  // validated
                sql.append("DESC".equalsIgnoreCase(s.getDir()) ? " DESC" : " ASC");
            }
        } else {
            sql.append(" ORDER BY created_at DESC");
        }

        int cap = spec.getLimit() == null ? DEFAULT_ROW_CAP : Math.min(HARD_ROW_CAP, Math.max(1, spec.getLimit()));
        sql.append(" LIMIT ").append(cap);  // integer literal — safe

        return new CompiledQuery(sql.toString(), params, labels);
    }

    private static void appendFilter(StringBuilder sql, List<Object> params, SavedReportSpec.Filter f) {
        String col = f.getField();  // allow-listed
        switch (f.getOp()) {
            case "EQ"   -> { sql.append(col).append(" = ?");      params.add(f.getValue()); }
            case "NEQ"  -> { sql.append(col).append(" <> ?");     params.add(f.getValue()); }
            case "LIKE" -> { sql.append(col).append(" ILIKE ?");  params.add("%" + nullSafe(f.getValue()) + "%"); }
            case "GT"   -> { sql.append(col).append(" > ?");      params.add(f.getValue()); }
            case "GTE"  -> { sql.append(col).append(" >= ?");     params.add(f.getValue()); }
            case "LT"   -> { sql.append(col).append(" < ?");      params.add(f.getValue()); }
            case "LTE"  -> { sql.append(col).append(" <= ?");     params.add(f.getValue()); }
            case "IN", "NOT_IN" -> {
                List<Object> vs = f.getValues();
                if (vs == null || vs.isEmpty()) {
                    throw AppException.badRequest("Operator " + f.getOp() + " needs non-empty values.");
                }
                sql.append(col).append("NOT_IN".equals(f.getOp()) ? " NOT IN (" : " IN (");
                for (int i = 0; i < vs.size(); i++) {
                    if (i > 0) sql.append(", ");
                    sql.append("?");
                    params.add(vs.get(i));
                }
                sql.append(")");
            }
            case "BETWEEN" -> {
                List<Object> vs = f.getValues();
                if (vs == null || vs.size() != 2) {
                    throw AppException.badRequest("BETWEEN needs exactly 2 values.");
                }
                sql.append(col).append(" BETWEEN ? AND ?");
                params.add(vs.get(0));
                params.add(vs.get(1));
            }
            case "IS_NULL"     -> sql.append(col).append(" IS NULL");
            case "IS_NOT_NULL" -> sql.append(col).append(" IS NOT NULL");
            default -> throw AppException.badRequest("Operator not allowed: " + f.getOp());
        }
    }

    private static String nullSafe(Object v) { return v == null ? "" : String.valueOf(v); }

    public List<Map<String, Object>> execute(CompiledQuery q) {
        List<Map<String, Object>> raw = jdbc.queryForList(q.sql(), q.params().toArray());
        // Re-label columns to human-friendly headers for the exporters.
        List<String> cols = q.labels();
        List<String> keys = new ArrayList<>(cols.size());
        // Retrieve original column keys in the same order as labels.
        for (String lbl : cols) {
            for (var e : COLUMNS.entrySet()) {
                if (e.getValue().equals(lbl)) { keys.add(e.getKey()); break; }
            }
        }
        List<Map<String, Object>> out = new ArrayList<>(raw.size());
        for (Map<String, Object> row : raw) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (int i = 0; i < cols.size(); i++) {
                m.put(cols.get(i), row.get(keys.get(i)));
            }
            out.add(m);
        }
        return out;
    }

    public record CompiledQuery(String sql, List<Object> params, List<String> labels) {}
}
