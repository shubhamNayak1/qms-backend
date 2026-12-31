package com.qms.module.security.audit.service;

import com.qms.common.exception.AppException;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.qms.common.entity.QmsEsignature;
import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.repository.QmsEsignatureRepository;
import com.qms.module.qms.common.repository.QmsRecordAttachmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Phase 4 Stage 5D — Inspector evidence-bundle generator.
 *
 * Produces a single ZIP with everything an auditor would ask for about
 * one record:
 *
 *   manifest.json           — record-id, record-number, generated-at,
 *                             generated-by, component list with
 *                             byte-counts
 *   record.json             — native row from the module's table
 *   audit_trail.csv         — field-level change log (qms_record_change_log)
 *   signatures.csv          — all e-signatures captured on the record
 *   attachments/            — every file attached to the record
 *
 * The PDF of the record is a UI-side export today; it is excluded from
 * the bundle here so the service stays free of circular deps on the QMS
 * module exporters. Follow-up work: inject GenericQmsPdfReportService and
 * add {@code record.pdf} alongside record.json.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditEvidenceService {

    private static final DateTimeFormatter TS_ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final Map<String, String> TABLES = Map.of(
            "CAPA",             "qms_capa",
            "DEVIATION",        "qms_deviation",
            "CHANGE_CONTROL",   "qms_change_control",
            "INCIDENT",         "qms_incident",
            "MARKET_COMPLAINT", "qms_market_complaint"
    );

    private final RecordChangeLogService  changeLogs;
    private final QmsEsignatureRepository esigns;
    private final QmsRecordAttachmentRepository attachments;

    @PersistenceContext
    private EntityManager em;

    @Transactional(readOnly = true)
    public byte[] build(String recordType, Long recordId, String requestedBy) {
        String table = TABLES.get(recordType == null ? "" : recordType.toUpperCase());
        if (table == null) throw AppException.badRequest("Unknown recordType: " + recordType);

        String recordNumber = resolveRecordNumber(table, recordId);
        if (recordNumber == null) {
            throw AppException.notFound(recordType + "/" + recordId);
        }

        try (ByteArrayOutputStream buf = new ByteArrayOutputStream();
             ZipOutputStream       zip = new ZipOutputStream(buf)) {

            byte[] recordJson = toJson(dumpRow(table, recordId));
            byte[] auditCsv   = toCsv(changeLogs.listFor(recordType, recordId));
            byte[] signCsv    = toCsvSigns(esigns
                    .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderBySignedAtDesc(recordType, recordId));
            put(zip, "record.json",     recordJson);
            put(zip, "audit_trail.csv", auditCsv);
            put(zip, "signatures.csv",  signCsv);
            Map<String, Long> sizes = new java.util.LinkedHashMap<>();
            sizes.put("record.json", (long) recordJson.length);
            sizes.put("audit_trail.csv", (long) auditCsv.length);
            sizes.put("signatures.csv", (long) signCsv.length);
            addAttachments(zip, QmsRecordType.valueOf(recordType.toUpperCase()), recordId, sizes);
            put(zip, "manifest.json", manifest(recordType, recordId, recordNumber, requestedBy, sizes));

            zip.finish();
            return buf.toByteArray();
        } catch (IOException ioe) {
            throw AppException.internalError("Failed to build evidence bundle: " + ioe.getMessage());
        }
    }

    // helpers ───────────────────────────────────────────────

    /** Every file attached to the record, under attachments/, one at a time: they can be large. */
    private void addAttachments(ZipOutputStream zip, QmsRecordType type, Long recordId, Map<String, Long> sizes) throws IOException {
        for (var info : attachments.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByUploadedAtAsc(type, recordId)) {
            var file = attachments.findByIdAndIsDeletedFalse(info.getId()).orElse(null);
            if (file == null) continue;
            String name = "attachments/" + file.getId() + "-" + file.getFileName().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
            put(zip, name, file.getData());
            sizes.put(name, (long) file.getData().length);
            em.detach(file);
        }
    }

    private String resolveRecordNumber(String table, Long id) {
        var rows = em.createNativeQuery(
                "SELECT record_number FROM " + table + " WHERE id = :id AND is_deleted = FALSE")
                .setParameter("id", id).getResultList();
        return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> dumpRow(String table, Long id) {
        var rows = em.createNativeQuery(
                "SELECT CAST(row_to_json(t) AS TEXT) FROM " + table + " t WHERE t.id = :id")
                .setParameter("id", id).getResultList();
        if (rows.isEmpty() || rows.get(0) == null) return Map.of();
        String raw = rows.get(0).toString();
        // row_to_json already gives us a JSON object string — surface it as-is
        return Map.of("__raw", raw);
    }

    private byte[] toJson(Map<String, Object> row) {
        Object raw = row.get("__raw");
        String json = raw == null ? "{}" : raw.toString();
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] toCsv(List<RecordChangeLog> entries) {
        StringBuilder sb = new StringBuilder()
                .append("changed_at,kind,field_key,field_label,old_value,new_value,actor,esign_id,reason\n");
        for (RecordChangeLog e : entries) {
            sb.append(csvDate(e.getChangedAt()))                                      .append(',')
              .append(csv(e.getChangeKind() == null ? "" : e.getChangeKind().name())) .append(',')
              .append(csv(nullSafe(e.getFieldKey())))                                 .append(',')
              .append(csv(nullSafe(e.getFieldLabel())))                               .append(',')
              .append(csv(nullSafe(e.getOldValue())))                                 .append(',')
              .append(csv(nullSafe(e.getNewValue())))                                 .append(',')
              .append(csv(nullSafe(e.getChangedByName())))                            .append(',')
              .append(csv(nullSafe(e.getElectronicSigId())))                          .append(',')
              .append(csv(nullSafe(e.getReason())))                                   .append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] toCsvSigns(List<QmsEsignature> signs) {
        StringBuilder sb = new StringBuilder()
                .append("signed_at,user,full_name,action,target_status,meaning\n");
        for (QmsEsignature s : signs) {
            sb.append(csvDate(s.getSignedAt()))               .append(',')
              .append(csv(nullSafe(s.getUserName())))          .append(',')
              .append(csv(nullSafe(s.getUserFullName())))      .append(',')
              .append(csv(nullSafe(s.getAction())))            .append(',')
              .append(csv(nullSafe(s.getTargetStatus())))      .append(',')
              .append(csv(nullSafe(s.getMeaning())))           .append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] manifest(String recordType, Long recordId, String recordNumber,
                            String requestedBy, Map<String, Long> sizes) {
        String components = sizes.entrySet().stream().map(e -> "    \"" + esc(e.getKey()) + "\": " + e.getValue())
                .collect(java.util.stream.Collectors.joining(",\n"));
        String s = "{\n"
                + "  \"recordType\":\""   + esc(recordType)   + "\",\n"
                + "  \"recordId\":"       + recordId          + ",\n"
                + "  \"recordNumber\":\"" + esc(recordNumber) + "\",\n"
                + "  \"generatedAt\":\""  + TS_ISO.format(LocalDateTime.now()) + "\",\n"
                + "  \"generatedBy\":\""  + esc(requestedBy == null ? "SYSTEM" : requestedBy) + "\",\n"
                + "  \"components\": {\n"
                + components + "\n"
                + "  }\n"
                + "}\n";
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static String csv(String v) {
        if (v == null) return "";
        boolean quote = v.contains(",") || v.contains("\"") || v.contains("\n");
        String out = v.replace("\"", "\"\"");
        return quote ? "\"" + out + "\"" : out;
    }

    private static String csvDate(LocalDateTime v) { return v == null ? "" : TS_ISO.format(v); }
    private static String esc(String v)             { return v == null ? "" : v.replace("\"", "\\\""); }
    private static String nullSafe(Object v)        { return v == null ? "" : v.toString(); }

}
