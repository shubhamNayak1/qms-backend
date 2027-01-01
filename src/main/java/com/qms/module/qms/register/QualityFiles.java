package com.qms.module.qms.register;

import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.controller.QmsRecordAttachmentController;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Files of things that are not workflow records: register entries, audits, earlier trainings. The caller checks who may see them. */
@Component
@RequiredArgsConstructor
public class QualityFiles {

    public static final String AUDIT = "AUDIT", TRAINING = "TRAINING";
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final JdbcTemplate       jdbc;
    private final OrgSecurityService org;

    public record Download(String name, byte[] data) {}

    public List<Map<String, Object>> list(String key, Long id) {
        return jdbc.query("SELECT id, file_name, size_bytes, uploaded_by_name, uploaded_at FROM qms_register_file WHERE register_key = ? AND record_id = ? ORDER BY id",
                (rs, n) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong(1)); m.put("fileName", rs.getString(2)); m.put("sizeBytes", rs.getLong(3));
                    m.put("uploadedBy", rs.getString(4)); m.put("uploadedAt", rs.getTimestamp(5).toLocalDateTime());
                    return m;
                }, key, id);
    }

    /** @return the name it is kept under */
    public String add(String key, Long id, MultipartFile file) {
        if (file == null || file.isEmpty()) throw AppException.badRequest("The file is empty.");
        if (file.getSize() > MAX_BYTES) throw AppException.badRequest("The file is larger than 10 MB.");
        String name = QmsRecordAttachmentController.plainName(file.getOriginalFilename());
        QmsRecordAttachmentController.requireAllowedType(name);
        try {
            jdbc.update("INSERT INTO qms_register_file (register_key, record_id, file_name, content_type, size_bytes, data, uploaded_by_name, uploaded_at) VALUES (?,?,?,?,?,?,?,?)",
                    key, id, name, file.getContentType(), file.getSize(), file.getBytes(), org.currentUser().map(u -> u.getFullName()).orElse(null), ZoneIds.nowApp());
        } catch (IOException e) { throw AppException.badRequest("The file could not be read."); }
        return name;
    }

    /** The file of exactly this thing. */
    public Download read(String key, Long id, Long fileId) {
        try {
            return jdbc.queryForObject("SELECT file_name, data FROM qms_register_file WHERE id = ? AND register_key = ? AND record_id = ?",
                    (rs, n) -> new Download(rs.getString(1), rs.getBytes(2)), fileId, key, id);
        } catch (EmptyResultDataAccessException e) { throw AppException.notFound("File", fileId); }
    }
}
