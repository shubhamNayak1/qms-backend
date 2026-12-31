package com.qms.module.qms.register;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.FactsPdf;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.qms.common.controller.QmsRecordAttachmentController;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What all quality registers share: open and overdue counts, files, history and the printout. */
@Service
@RequiredArgsConstructor
public class RegisterService {

    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final RegisterAccess access;
    private final ObjectMapper json;
    private final PdfTemplateService design;

    @Transactional(readOnly = true)
    public Map<String, Map<String, Object>> overview() {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Register r : Register.values()) {
            String due = r.getDueColumn() == null ? "0" : "COUNT(*) FILTER (WHERE " + r.getOpenWhere() + " AND " + r.getDueColumn() + " < ?)";
            Object[] args = r.getDueColumn() == null ? new Object[0] : new Object[]{LocalDate.now(ZoneIds.app())};
            out.put(r.name(), jdbc.queryForMap("SELECT COUNT(*) FILTER (WHERE " + r.getOpenWhere() + ") AS open, " + due
                    + " AS overdue FROM " + r.getTable() + " WHERE is_deleted = FALSE", args));
        }
        out.get("OOT").put("overdue", jdbc.queryForObject("SELECT COUNT(*) FROM qms_oot_signal WHERE is_deleted = FALSE AND acknowledged_at IS NULL", Long.class));
        return out;
    }

    /** Names for owners and analysts; not everyone here may read the user list. */
    @Transactional(readOnly = true)
    public List<String> people() {
        return jdbc.queryForList("SELECT DISTINCT TRIM(CONCAT(first_name, ' ', last_name)) AS n FROM users WHERE is_deleted = FALSE AND is_active AND NOT COALESCE(is_system, FALSE) ORDER BY n", String.class);
    }

    // ── Files ──

    @Transactional(readOnly = true)
    public List<Map<String, Object>> files(Register r, Long id) {
        return jdbc.query("SELECT id, file_name, size_bytes, uploaded_by_name, uploaded_at FROM qms_register_file WHERE register_key = ? AND record_id = ? ORDER BY id",
                (rs, n) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong(1)); m.put("fileName", rs.getString(2)); m.put("sizeBytes", rs.getLong(3));
                    m.put("uploadedBy", rs.getString(4)); m.put("uploadedAt", rs.getTimestamp(5).toLocalDateTime());
                    return m;
                }, r.name(), id);
    }

    @Audited(action = AuditAction.UPLOAD, module = AuditModule.QMS, entityType = "RegisterFile", description = "File added to a quality register")
    @Transactional
    public Map<String, Object> addFile(Register r, Long id, MultipartFile file) {
        if (!access.may(r.getFilePermission())) throw AppException.forbidden("You may not add files here.");
        row(r, id);
        if (file == null || file.isEmpty()) throw AppException.badRequest("The file is empty.");
        if (file.getSize() > MAX_BYTES) throw AppException.badRequest("The file is larger than 10 MB.");
        String name = QmsRecordAttachmentController.plainName(file.getOriginalFilename());
        QmsRecordAttachmentController.requireAllowedType(name);
        try {
            jdbc.update("INSERT INTO qms_register_file (register_key, record_id, file_name, content_type, size_bytes, data, uploaded_by_name, uploaded_at) VALUES (?,?,?,?,?,?,?,?)",
                    r.name(), id, name, file.getContentType(), file.getSize(), file.getBytes(), access.me().getFullName(), ZoneIds.nowApp());
        } catch (IOException e) { throw AppException.badRequest("The file could not be read."); }
        com.qms.module.audit.context.AuditContextHolder.set(com.qms.module.audit.context.AuditContext.builder().entityType(r.getAuditType()).entityId(id)
                .description("File added: " + name).build());
        return Map.of("fileName", name);
    }

    public record Download(String name, byte[] data) {}

    @Transactional(readOnly = true)
    public Download file(Long fileId) {
        try {
            return jdbc.queryForObject("SELECT file_name, data FROM qms_register_file WHERE id = ?", (rs, n) -> new Download(rs.getString(1), rs.getBytes(2)), fileId);
        } catch (EmptyResultDataAccessException e) { throw AppException.notFound("File", fileId); }
    }

    // ── History ──

    @Transactional(readOnly = true)
    public List<Map<String, Object>> history(Register r, Long id) {
        return jdbc.query("SELECT event_timestamp, COALESCE(user_full_name, username), description, signature_reason FROM audit_logs "
                        + "WHERE module = 'QMS' AND entity_type = ? AND entity_id = ? AND outcome = 'SUCCESS' ORDER BY id DESC LIMIT 200",
                (rs, n) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("at", rs.getTimestamp(1).toLocalDateTime()); m.put("who", rs.getString(2));
                    m.put("what", rs.getString(3)); m.put("reason", rs.getString(4));
                    return m;
                }, r.getAuditType(), id);
    }

    // ── Printout ──

    @Transactional(readOnly = true)
    public Download pdf(Register r, Long id) {
        Map<String, Object> row = row(r, id);
        List<String[]> facts = new ArrayList<>();
        r.getFacts().forEach((label, col) -> { String v = FactsPdf.text(label, row.get(col)); if (!v.isEmpty()) facts.add(new String[]{label, v}); });
        Map<String, List<Map<String, Object>>> parts = new LinkedHashMap<>();
        r.getParts().forEach(p -> parts.put(p.title(), jdbc.queryForList(p.sql(), id)));
        if (r == Register.APR && row.get("counts_json") != null) collected(String.valueOf(row.get("counts_json")), parts);
        String number = FactsPdf.text(row.get(r.getNumberColumn()));
        return new Download(number.replaceAll("[^A-Za-z0-9._-]+", "_") + ".pdf",
                FactsPdf.of(design.companyName(), design.sharedLogoImage(), r.getTitle(), number, FactsPdf.text(row.get(r.getNameColumn())), facts, parts, access.me().getFullName()));
    }

    private void collected(String counts, Map<String, List<Map<String, Object>>> parts) {
        try {
            Map<String, Object> all = json.readValue(counts, new TypeReference<>() {});
            all.forEach((key, rows) -> {
                if (!(rows instanceof List<?> list)) return;
                List<Map<String, Object>> t = new ArrayList<>();
                for (Object o : list) if (o instanceof Map<?, ?> m) {
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("Number", m.get("number")); line.put("Title", m.get("title")); line.put("Status", m.get("status"));
                    t.add(line);
                }
                parts.put(switch (key) {
                    case "changeControls" -> "Change controls"; case "ootSignals" -> "Out-of-trend signals"; case "oos" -> "OOS"; case "capas" -> "CAPAs";
                    default -> Character.toUpperCase(key.charAt(0)) + key.substring(1);
                }, t);
            });
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private Map<String, Object> row(Register r, Long id) {
        return jdbc.queryForList("SELECT * FROM " + r.getTable() + " WHERE is_deleted = FALSE AND id = ?", id).stream().findFirst()
                .orElseThrow(() -> AppException.notFound(r.getTitle(), id));
    }
}
