package com.qms.module.dms.template;

import org.apache.poi.xwpf.usermodel.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Fills {{title}}, {{number}} and the like in a Word file, also in tables, headers and footers. */
final class WordFiller {

    private WordFiller() {}

    static byte[] fill(byte[] docx, Map<String, String> values) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx)); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            body(doc, values);
            for (XWPFHeader h : doc.getHeaderList()) body(h, values);
            for (XWPFFooter f : doc.getFooterList()) body(f, values);
            doc.write(out);
            return out.toByteArray();
        }
    }

    private static void body(IBody body, Map<String, String> values) {
        body.getParagraphs().forEach(p -> paragraph(p, values));
        for (XWPFTable t : body.getTables()) for (XWPFTableRow r : t.getRows()) for (XWPFTableCell c : r.getTableCells()) body(c, values);
    }

    /** Word often splits one word over several runs; the first run of the paragraph's mark keeps its look. */
    private static void paragraph(XWPFParagraph p, Map<String, String> values) {
        for (Map.Entry<String, String> e : values.entrySet()) {
            String mark = "{{" + e.getKey() + "}}";
            for (int guard = 0; guard < 50; guard++) {
                List<XWPFRun> runs = p.getRuns();
                StringBuilder all = new StringBuilder();
                int[] startOf = new int[runs.size()];
                for (int i = 0; i < runs.size(); i++) { startOf[i] = all.length(); all.append(text(runs.get(i))); }
                int from = all.indexOf(mark), to = from + mark.length();
                if (from < 0) break;
                for (int i = runs.size() - 1; i >= 0; i--) {
                    String t = text(runs.get(i));
                    int a = Math.max(from - startOf[i], 0), b = Math.min(to - startOf[i], t.length());
                    if (a >= b) continue;
                    boolean first = startOf[i] <= from;
                    runs.get(i).setText(t.substring(0, a) + (first ? e.getValue() : "") + t.substring(b), 0);
                }
            }
        }
    }

    /** Only the first text of a run can be written back; runs with several (after a tab or break) keep the rest. */
    private static String text(XWPFRun r) { String t = r.getText(0); return t == null ? "" : t; }
}
