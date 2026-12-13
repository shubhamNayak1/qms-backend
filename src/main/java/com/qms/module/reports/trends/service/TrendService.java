package com.qms.module.reports.trends.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.reports.trends.dto.TrendResponse;
import com.qms.module.reports.trends.dto.TrendSeries;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Phase 3 Block #9 — Cross-record trend aggregator.
 *
 * Nine sub-views: capa, deviation, incident, change_control, market_complaint,
 * action_plan, effectiveness_check, oos, oot.
 *
 * Each view runs a parameterised native SQL that:
 *   (a) fills every bucket in the window (left outer join on a date_trunc series)
 *   (b) counts matching rows in each bucket
 *
 * Native SQL is intentional — it keeps the aggregator pluggable without
 * dragging every module's entity into the reports package, and lets us
 * reuse date_trunc/generate_series which JPQL does not expose.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrendService {

    @PersistenceContext
    private final EntityManager em;

    private static final DateTimeFormatter LABEL_MONTH = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter LABEL_WEEK  = DateTimeFormatter.ofPattern("yyyy-'W'ww");

    private static final Map<String, Config> VIEWS = Map.ofEntries(
            // view key                        table                          dateCol         series col
            Map.entry("capa",                new Config("qms_capa",                "created_at", "status")),
            Map.entry("deviation",           new Config("qms_deviation",           "created_at", "status")),
            Map.entry("incident",            new Config("qms_incident",            "created_at", "status")),
            Map.entry("change_control",      new Config("qms_change_control",      "created_at", "status")),
            Map.entry("market_complaint",    new Config("qms_market_complaint",    "created_at", "status")),
            Map.entry("audit_schedule",      new Config("qms_audit_schedule",      "created_at", "status")),
            Map.entry("oos",                 new Config("qms_oos",                 "created_at", "status")),
            Map.entry("oot",                 new Config("qms_oot_signal",          "created_at", "severity")),
            Map.entry("recall",              new Config("qms_recall",              "created_at", "status"))
    );

    private record Config(String table, String dateCol, String bucketCol) {}

    @Transactional(readOnly = true)
    public TrendResponse trend(String view, LocalDate from, LocalDate to, String bucket) {
        Config cfg = VIEWS.get(view);
        if (cfg == null) throw AppException.badRequest("Unknown trend view: " + view);
        LocalDate today = LocalDate.now(ZoneIds.app());
        if (from == null) from = today.minusMonths(11).withDayOfMonth(1);
        if (to   == null) to   = today;
        if ("week".equalsIgnoreCase(bucket)) {
            return weekly(view, cfg, from, to);
        }
        return monthly(view, cfg, from, to);
    }

    private TrendResponse monthly(String view, Config cfg, LocalDate from, LocalDate to) {
        String sql =
                "WITH months AS ( " +
                "  SELECT generate_series( " +
                "    date_trunc('month', CAST(:fromDate AS date)), " +
                "    date_trunc('month', CAST(:toDate   AS date)), " +
                "    interval '1 month') AS bucket " +
                ") " +
                "SELECT m.bucket AS bucket, " +
                "       COALESCE(t." + cfg.bucketCol() + ", 'UNKNOWN') AS series, " +
                "       COUNT(t.id) AS cnt " +
                "FROM months m " +
                "LEFT JOIN " + cfg.table() + " t " +
                "  ON t.is_deleted = FALSE " +
                " AND date_trunc('month', t." + cfg.dateCol() + ") = m.bucket " +
                " AND t." + cfg.dateCol() + " <= CAST(:toDate AS date) " +
                "GROUP BY m.bucket, series " +
                "ORDER BY m.bucket";

        List<Object[]> rows = em.createNativeQuery(sql)
                .setParameter("fromDate", Date.valueOf(from))
                .setParameter("toDate",   Date.valueOf(to))
                .getResultList();

        return assemble(view, from, to, "month", rows, LABEL_MONTH);
    }

    private TrendResponse weekly(String view, Config cfg, LocalDate from, LocalDate to) {
        String sql =
                "WITH wk AS ( " +
                "  SELECT generate_series( " +
                "    date_trunc('week', CAST(:fromDate AS date)), " +
                "    date_trunc('week', CAST(:toDate   AS date)), " +
                "    interval '1 week') AS bucket " +
                ") " +
                "SELECT w.bucket AS bucket, " +
                "       COALESCE(t." + cfg.bucketCol() + ", 'UNKNOWN') AS series, " +
                "       COUNT(t.id) AS cnt " +
                "FROM wk w " +
                "LEFT JOIN " + cfg.table() + " t " +
                "  ON t.is_deleted = FALSE " +
                " AND date_trunc('week', t." + cfg.dateCol() + ") = w.bucket " +
                " AND t." + cfg.dateCol() + " <= CAST(:toDate AS date) " +
                "GROUP BY w.bucket, series " +
                "ORDER BY w.bucket";

        List<Object[]> rows = em.createNativeQuery(sql)
                .setParameter("fromDate", Date.valueOf(from))
                .setParameter("toDate",   Date.valueOf(to))
                .getResultList();

        return assemble(view, from, to, "week", rows, LABEL_WEEK);
    }

    private TrendResponse assemble(String view, LocalDate from, LocalDate to, String bucket,
                                   List<Object[]> rows, DateTimeFormatter labeller) {
        // bucket → (series → count)
        TreeMap<LocalDate, Map<String, Long>> grouped = new TreeMap<>();
        for (Object[] r : rows) {
            LocalDate bk = toLocalDate(r[0]);
            String series = r[1] == null ? "UNKNOWN" : String.valueOf(r[1]);
            long cnt = r[2] == null ? 0 : ((Number) r[2]).longValue();
            grouped.computeIfAbsent(bk, k -> new LinkedHashMap<>()).put(series, cnt);
        }

        List<LocalDate> buckets = new ArrayList<>(grouped.keySet());
        List<String>    labels  = buckets.stream().map(labeller::format).toList();

        // Discover series names in deterministic order
        LinkedHashSet<String> seriesNames = new LinkedHashSet<>();
        grouped.values().forEach(m -> seriesNames.addAll(m.keySet()));

        List<TrendSeries> out = new ArrayList<>();
        for (String s : seriesNames) {
            List<TrendSeries.Point> pts = new ArrayList<>();
            for (LocalDate bk : buckets) {
                long v = grouped.getOrDefault(bk, Map.of()).getOrDefault(s, 0L);
                pts.add(new TrendSeries.Point(bk, v));
            }
            out.add(TrendSeries.builder().name(s).points(pts).build());
        }

        return TrendResponse.builder()
                .view(view)
                .from(from).to(to)
                .bucket(bucket)
                .bucketLabels(labels)
                .series(out)
                .build();
    }

    private static LocalDate toLocalDate(Object o) {
        if (o instanceof java.sql.Timestamp ts)  return ts.toLocalDateTime().toLocalDate();
        if (o instanceof java.sql.Date d)        return d.toLocalDate();
        if (o instanceof java.util.Date d)       return new Date(d.getTime()).toLocalDate();
        if (o instanceof LocalDate ld)           return ld;
        if (o instanceof BigInteger)             return LocalDate.now();
        return LocalDate.parse(String.valueOf(o).substring(0, 10));
    }
}
