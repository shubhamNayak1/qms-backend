package com.qms.module.qms.common.export;

import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.qms.common.enums.QmsRecordType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.util.List;
import java.util.Map;

/** The action plans and target date extensions of a record, for its status report. Null when there are none. */
@Component
@RequiredArgsConstructor
public class PlanPdfTables {

    private static final Font HEAD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8), BODY = FontFactory.getFont(FontFactory.HELVETICA, 8);

    private final JdbcTemplate jdbc;

    public PdfPTable actions(QmsRecordType type, Long id) {
        return table(new float[]{0.9f, 1.4f, 3f, 1.1f, 1.7f, 1.1f, 2.2f}, new String[]{"No.", "Department", "Action", "Target date", "Extended to", "Status", "Action taken"},
                jdbc.queryForList("""
                SELECT 'AI-' || LPAD(CAST(a.id AS varchar), 6, '0') AS a, c.department_name AS b, a.description || CASE WHEN a.mandatory THEN '' ELSE ' (not mandatory)' END AS c,
                       TO_CHAR(a.target_date, 'DD Mon YYYY') AS d, TO_CHAR(a.extension_date, 'DD Mon YYYY') || ' (' || (a.extension_date - a.target_date) || ' days): ' || COALESCE(a.extension_reason, '') AS e,
                       INITCAP(REPLACE(a.status, '_', ' ')) AS f, CONCAT_WS(', ', a.action_taken, a.completed_by_name, TO_CHAR(a.completed_at, 'DD Mon YYYY')) AS g
                  FROM qms_department_action_items a JOIN qms_department_comments c ON c.id = a.dept_comment_id
                 WHERE c.record_type = ? AND c.record_id = ? AND NOT a.is_deleted AND NOT c.is_deleted ORDER BY a.id""", type.name(), id));
    }

    public PdfPTable extensions(QmsRecordType type, Long id) {
        return table(new float[]{1.1f, 1.1f, 0.7f, 3f, 1f, 2f, 2f}, new String[]{"From", "To", "Days", "Justification", "Status", "Asked by", "Decided by"},
                jdbc.queryForList("""
                SELECT TO_CHAR(h.previous_target_date, 'DD Mon YYYY') AS a, TO_CHAR(h.requested_date, 'DD Mon YYYY') AS b, h.requested_date - h.previous_target_date AS c,
                       h.reason_text AS d, INITCAP(h.status) AS e, CONCAT_WS(', ', NULLIF(TRIM(CONCAT(q.first_name, ' ', q.last_name)), ''), TO_CHAR(h.requested_at, 'DD Mon YYYY')) AS f,
                       CONCAT_WS(', ', NULLIF(TRIM(CONCAT(z.first_name, ' ', z.last_name)), ''), TO_CHAR(h.decided_at, 'DD Mon YYYY'), h.decision_remark) AS g
                  FROM qms_tcd_extension_history h LEFT JOIN users q ON q.id = h.requested_by_id LEFT JOIN users z ON z.id = h.decided_by_id
                 WHERE h.record_type = ? AND h.record_id = ? AND NOT h.is_deleted ORDER BY h.requested_at""", type.name(), id));
    }

    private static PdfPTable table(float[] widths, String[] heads, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) return null;
        PdfPTable t = new PdfPTable(widths);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        for (String h : heads) t.addCell(cell(h, HEAD, new Color(240, 240, 240)));
        for (Map<String, Object> r : rows) for (Object v : r.values()) t.addCell(cell(v == null || v.toString().isBlank() ? "-" : v.toString(), BODY, Color.WHITE));
        return t;
    }

    private static PdfPCell cell(String text, Font font, Color fill) {
        PdfPCell c = new PdfPCell(new Phrase(text, font));
        c.setPadding(4);
        c.setBackgroundColor(fill);
        c.setBorderColor(new Color(180, 180, 180));
        return c;
    }
}
