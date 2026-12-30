package com.qms.module.dms.text;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.hssf.extractor.ExcelExtractor;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xssf.extractor.XSSFExcelExtractor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

import java.io.ByteArrayInputStream;
import java.util.Locale;

/** Takes the text out of PDF, Word, Excel and PowerPoint files. */
@Slf4j
public final class TextReader {

    /** Enough for several hundred pages; longer texts are cut there. */
    public static final int MAX = 600_000;

    private TextReader() {}

    /** @param note null when all text was read, otherwise what is missing */
    public record Result(String text, String note) {}

    public static Result read(byte[] file, String mimeType) {
        String mime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);
        try {
            String text;
            if (mime.contains("pdf")) text = pdf(file);
            else if (mime.contains("wordprocessingml")) try (XWPFDocument d = new XWPFDocument(new ByteArrayInputStream(file)); XWPFWordExtractor x = new XWPFWordExtractor(d)) { text = x.getText(); }
            else if (mime.contains("spreadsheetml")) try (XSSFWorkbook w = new XSSFWorkbook(new ByteArrayInputStream(file)); XSSFExcelExtractor x = new XSSFExcelExtractor(w)) { text = x.getText(); }
            else if (mime.contains("presentationml")) text = slides(file);
            else if (mime.contains("ms-excel")) try (HSSFWorkbook w = new HSSFWorkbook(new ByteArrayInputStream(file)); ExcelExtractor x = new ExcelExtractor(w)) { text = x.getText(); }
            else return new Result("", mime.startsWith("image/") ? "This is a picture, so it has no text to read." : "The text of this kind of file can't be read. Save it as PDF or in a newer Office format.");
            text = text.replace("\u0000", "").replaceAll("[ \\t\\u00a0]+", " ").replaceAll(" ?\\R ?", "\n").replaceAll("\n{3,}", "\n\n").trim();
            if (text.isBlank()) return new Result("", "The file holds no text, probably because it was scanned.");
            return text.length() > MAX ? new Result(text.substring(0, MAX), "Only the first part of this long file was read.") : new Result(text, null);
        } catch (Exception | StackOverflowError | NoClassDefFoundError ex) {
            log.warn("No text taken from a {} file: {}", mime, ex.toString());
            return new Result("", "The text of this file could not be read, probably because it is protected or damaged.");
        }
    }

    private static String pdf(byte[] file) throws Exception {
        PdfReader reader = new PdfReader(file);
        try {
            PdfTextExtractor x = new PdfTextExtractor(reader);
            StringBuilder out = new StringBuilder();
            for (int p = 1; p <= reader.getNumberOfPages() && out.length() <= MAX; p++) out.append(x.getTextFromPage(p)).append('\n');
            return out.toString();
        } finally { reader.close(); }
    }

    private static String slides(byte[] file) throws Exception {
        try (XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(file))) {
            StringBuilder out = new StringBuilder();
            show.getSlides().forEach(s -> { for (XSLFShape shape : s.getShapes()) if (shape instanceof XSLFTextShape t) out.append(t.getText()).append('\n'); });
            return out.toString();
        }
    }
}
