package com.qms.module.dashboard.insights;

import java.sql.Date;
import java.sql.Timestamp;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Reads values of plain SQL rows. */
public final class SqlValues {

    private SqlValues() {}

    public static LocalDate toDate(Object o) {
        if (o == null) return null;
        if (o instanceof Date d) return d.toLocalDate();
        if (o instanceof Timestamp t) return t.toLocalDateTime().toLocalDate();
        if (o instanceof java.time.LocalDate l) return l;
        if (o instanceof java.time.LocalDateTime l) return l.toLocalDate();
        if (o instanceof java.time.Instant i) return i.atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        if (o instanceof java.time.OffsetDateTime odt) return odt.toLocalDate();
        if (o instanceof BigDecimal) return null;
        return LocalDate.parse(o.toString().substring(0, 10));
    }

    public static String nz(String s) { return s == null ? "" : s; }
}
