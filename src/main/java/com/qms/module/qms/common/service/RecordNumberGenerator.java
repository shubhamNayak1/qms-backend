package com.qms.module.qms.common.service;

import com.qms.common.enums.QmsRecordType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Generates unique, sequential record numbers for all QMS sub-modules.
 *
 * Format:  {PREFIX}-{YYYYMM}-{NNNN}
 * Example: CAPA-202404-0001 / DEV-202404-0023 / INC-202404-0007
 *
 * The sequence is per-module, per-month. It resets at the start of each month.
 * The next number follows the highest one in the table. Whoever asks first holds a
 * lock until their record is saved, so two people never get the same number. Call it
 * inside the transaction that saves the record.
 *
 * Each sub-module service injects this and calls generate(type, tableName).
 */
@Component
@RequiredArgsConstructor
public class RecordNumberGenerator {

    private final JdbcTemplate jdbcTemplate;
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyyMM");

    /**
     * @param type      the QMS sub-module type (determines the prefix)
     * @param tableName the actual DB table name (e.g. "qms_capa")
     */
    public String generate(QmsRecordType type, String tableName) {
        String yearMonth = MONTH_FMT.format(LocalDate.now());
        String prefix    = type.getPrefix() + "-" + yearMonth + "-";

        oneAtATime(tableName);
        Integer last = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(CAST(SUBSTRING(record_number FROM '([0-9]{1,9})$') AS INTEGER)), 0) FROM " + tableName +
                " WHERE record_number LIKE ?",
                Integer.class,
                prefix + "%"
        );

        int next = (last == null ? 0 : last) + 1;
        return prefix + String.format("%04d", next);
    }

    /** Holds back anyone else numbering the same kind of record until this transaction ends. */
    public void oneAtATime(String kind) {
        jdbcTemplate.query("SELECT pg_advisory_xact_lock(hashtext(?))", rs -> null, "qms:" + kind);
    }
}
