package com.qms.module.reports.custom.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.module.reports.custom.dto.SavedReportSpec;
import com.qms.module.reports.custom.service.ReportSources.Col;
import com.qms.module.reports.custom.service.ReportSources.Scope;
import com.qms.module.reports.custom.service.ReportSources.Source;
import com.qms.module.reports.custom.service.ReportSources.Type;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Safe compiler + executor for a SavedReportSpec over one of the
 * {@link ReportSources report sources} (quality records, users,
 * permissions, documents, training, audit trail, …).
 *
 * Invariants (any violation → AppException.badRequest, never silent coerce):
 *   • The source is one of ReportSources; every referenced column is on
 *     that source's allow-list (hidden "_" helper columns never are).
 *   • Every operator is on {@link #OPERATORS}.
 *   • Every user value is bound as a JDBC ? parameter, cast to the
 *     column's type (date / number) by a fixed string from this class.
 *   • The caller's row rule (Scope) is always ANDed in.
 *   • Row cap is clamped to {@link #HARD_ROW_CAP}.
 */
@Component
@RequiredArgsConstructor
public class CustomReportCompiler {

    public static final int HARD_ROW_CAP = 100_000;
    public static final int DEFAULT_ROW_CAP = 5_000;

    static final Set<String> OPERATORS = Set.of(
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

    public Source source(SavedReportSpec spec) {
        Source s = ReportSources.get(spec == null ? null : spec.getSource());
        if (s == null) throw AppException.badRequest("Unknown report type: " + spec.getSource());
        return s;
    }

    public void validate(SavedReportSpec spec) {
        if (spec == null) throw AppException.badRequest("Report definition is required.");
        Source src = source(spec);
        Map<String, Col> cols = src.columns();
        if (spec.getColumns() == null || spec.getColumns().isEmpty()) {
            throw AppException.badRequest("At least one column is required.");
        }
        for (String c : spec.getColumns()) {
            if (!cols.containsKey(c)) throw AppException.badRequest("Column not allowed: " + c);
        }
        if (spec.getFilters() != null) {
            for (SavedReportSpec.Filter f : spec.getFilters()) {
                if (f == null || f.getField() == null || !cols.containsKey(f.getField())) {
                    throw AppException.badRequest("Filter field not allowed: " + (f == null ? "null" : f.getField()));
                }
                if (f.getOp() == null || !OPERATORS.contains(f.getOp())) {
                    throw AppException.badRequest("Operator not allowed: " + f.getOp());
                }
            }
        }
        if (spec.getSort() != null) {
            for (SavedReportSpec.Sort s : spec.getSort()) {
                if (s == null || s.getField() == null || !cols.containsKey(s.getField())) {
                    throw AppException.badRequest("Sort field not allowed: " + (s == null ? "null" : s.getField()));
                }
            }
        }
    }

    /** Compile the spec, with the caller's row rule, into a parameterised query. */
    public CompiledQuery compile(SavedReportSpec spec, Scope scope) {
        validate(spec);
        Source src = source(spec);

        StringBuilder sql = new StringBuilder("SELECT ");
        List<String> keys = new ArrayList<>(spec.getColumns());
        List<String> labels = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) sql.append(", ");
            sql.append(keys.get(i));                 // validated against the allow-list
            labels.add(src.columns().get(keys.get(i)).label());
        }
        sql.append(" FROM (").append(src.sql()).append(") t");

        List<Object> params = new ArrayList<>();
        List<String> where = new ArrayList<>();
        if (scope != null && scope.where() != null) {
            where.add(scope.where());
            params.addAll(scope.params());
        }
        if (spec.getFilters() != null) {
            for (SavedReportSpec.Filter f : spec.getFilters()) {
                StringBuilder one = new StringBuilder();
                appendFilter(one, params, f, src.columns().get(f.getField()).type());
                where.add(one.toString());
            }
        }
        if (!where.isEmpty()) sql.append(" WHERE ").append(String.join(" AND ", where));

        if (spec.getSort() != null && !spec.getSort().isEmpty()) {
            sql.append(" ORDER BY ");
            for (int i = 0; i < spec.getSort().size(); i++) {
                SavedReportSpec.Sort s = spec.getSort().get(i);
                if (i > 0) sql.append(", ");
                sql.append(s.getField());  // validated
                sql.append("DESC".equalsIgnoreCase(s.getDir()) ? " DESC NULLS LAST" : " ASC NULLS LAST");
            }
        } else {
            sql.append(" ORDER BY ").append(src.defaultSort());
        }

        int cap = spec.getLimit() == null ? DEFAULT_ROW_CAP : Math.min(HARD_ROW_CAP, Math.max(1, spec.getLimit()));
        sql.append(" LIMIT ").append(cap);  // integer literal — safe

        return new CompiledQuery(sql.toString(), params, keys, labels);
    }

    /**
     * Values arrive as strings (JSON). Comparing them straight against a
     * timestamp or numeric column made PostgreSQL reject the query, so the
     * column side and the placeholder are cast to the column's type. The
     * cast type is a fixed string; the value stays a bound parameter.
     */
    private static String lhs(String col, Type type) {
        return type == Type.DATE ? "CAST(" + col + " AS date)" : col;
    }

    private static String ph(Type type) {
        return switch (type) {
            case DATE -> "CAST(? AS date)";
            case NUMBER -> "CAST(? AS numeric)";
            default -> "?";
        };
    }

    private static void appendFilter(StringBuilder sql, List<Object> params, SavedReportSpec.Filter f, Type type) {
        String col = f.getField();  // allow-listed
        String l = lhs(col, type), p = ph(type);
        switch (f.getOp()) {
            case "EQ"   -> { sql.append(l).append(" = ").append(p);   params.add(f.getValue()); }
            case "NEQ"  -> { sql.append("(").append(l).append(" <> ").append(p).append(" OR ").append(col).append(" IS NULL)");
                             params.add(f.getValue()); }
            case "LIKE" -> { sql.append("CAST(").append(col).append(" AS text) ILIKE ?");
                             params.add("%" + nullSafe(f.getValue()) + "%"); }
            case "GT"   -> { sql.append(l).append(" > ").append(p);   params.add(f.getValue()); }
            case "GTE"  -> { sql.append(l).append(" >= ").append(p);  params.add(f.getValue()); }
            case "LT"   -> { sql.append(l).append(" < ").append(p);   params.add(f.getValue()); }
            case "LTE"  -> { sql.append(l).append(" <= ").append(p);  params.add(f.getValue()); }
            case "IN", "NOT_IN" -> {
                List<Object> vs = f.getValues();
                if (vs == null || vs.isEmpty()) {
                    throw AppException.badRequest("Operator " + f.getOp() + " needs non-empty values.");
                }
                sql.append(l).append("NOT_IN".equals(f.getOp()) ? " NOT IN (" : " IN (");
                for (int i = 0; i < vs.size(); i++) {
                    if (i > 0) sql.append(", ");
                    sql.append(p);
                    params.add(vs.get(i));
                }
                sql.append(")");
            }
            case "BETWEEN" -> {
                List<Object> vs = f.getValues();
                if (vs == null || vs.size() != 2) {
                    throw AppException.badRequest("BETWEEN needs exactly 2 values.");
                }
                sql.append(l).append(" BETWEEN ").append(p).append(" AND ").append(p);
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
        List<Map<String, Object>> out = new ArrayList<>(raw.size());
        for (Map<String, Object> row : raw) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (int i = 0; i < q.keys().size(); i++) m.put(q.labels().get(i), row.get(q.keys().get(i)));
            out.add(m);
        }
        return out;
    }

    /** Up to 60 distinct values of each pick-list column, for the builder's quick filters. Reads the source once. */
    public Map<String, List<String>> distinctValues(Source src, Scope scope) {
        List<Col> picks = src.columns().values().stream().filter(Col::pick).toList();
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (picks.isEmpty()) return out;
        boolean limited = scope != null && scope.where() != null;
        StringBuilder sql = new StringBuilder("WITH t AS MATERIALIZED (SELECT * FROM (").append(src.sql()).append(") s")
                .append(limited ? " WHERE " + scope.where() : "").append(") ");
        for (int i = 0; i < picks.size(); i++) {
            String c = picks.get(i).key();
            out.put(c, new ArrayList<>());
            sql.append(i == 0 ? "" : " UNION ALL ").append("SELECT ").append(i).append(" AS n, v FROM (SELECT DISTINCT CAST(").append(c)
               .append(" AS text) AS v FROM t WHERE ").append(c).append(" IS NOT NULL ORDER BY 1 LIMIT 60) c").append(i);
        }
        jdbc.query(sql.append(" ORDER BY n, v").toString(), rs -> { out.get(picks.get(rs.getInt(1)).key()).add(rs.getString(2)); },
                (limited ? scope.params() : List.of()).toArray());
        return out;
    }

    public record CompiledQuery(String sql, List<Object> params, List<String> keys, List<String> labels) {}
}
